package com.lanchess.server.game;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveList;
import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.PieceColor;
import com.lanchess.common.model.Termination;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.server.ServiceException;

import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * Rules and clocks of one game, with no networking. The server is the only authority:
 * every move is checked here against chesslib's legal move list.
 */
public final class GameSession {
    public record Outcome(String result, PieceColor winner, Termination termination) {
        static Outcome win(PieceColor winner, Termination t) {
            return new Outcome(winner == PieceColor.WHITE ? "1-0" : "0-1", winner, t);
        }

        static Outcome draw(Termination t) {
            return new Outcome("1/2-1/2", null, t);
        }
    }

    /** What a move did, for broadcasting and persistence. */
    public record Played(String uci, String san, String fen, int ply, long whiteMs, long blackMs) {}

    private final long id;
    private final GameSettings settings;
    private final long whiteId;
    private final long blackId;
    private final LongSupplier clock;
    private final Board board = new Board();
    private MoveList moves = new MoveList();
    private final List<String> sans = new ArrayList<>();
    private final List<String> ucis = new ArrayList<>();
    private long whiteMs;
    private long blackMs;
    private long turnStart;
    private Outcome outcome;

    public GameSession(long id, GameSettings settings, long whiteId, long blackId, LongSupplier clock) {
        this.id = id;
        this.settings = settings;
        this.whiteId = whiteId;
        this.blackId = blackId;
        this.clock = clock;
        this.whiteMs = settings.baseSec() * 1000L;
        this.blackMs = whiteMs;
        this.turnStart = clock.getAsLong();
    }

    // ---------------------------------------------------------------- moves

    /** Applies a move by `side`. Caller must call flagFallen() first. */
    public Played move(PieceColor side, String uci) {
        requireRunning();
        if (side != toMove()) throw new ServiceException(ErrorCode.NOT_ALLOWED, "Sıra sende değil.");
        Move m = parse(uci);
        if (m == null || !board.legalMoves().contains(m)) {
            throw new ServiceException(ErrorCode.NOT_ALLOWED, "Geçersiz hamle.");
        }
        long now = clock.getAsLong();
        long left = remaining(side, now) + settings.incSec() * 1000L;
        if (side == PieceColor.WHITE) whiteMs = left; else blackMs = left;
        turnStart = now;

        board.doMove(m);
        moves.add(m);
        String san = moves.toSanArray()[moves.size() - 1];
        sans.add(san);
        String norm = uci; // validated, lower-case
        ucis.add(norm);
        detectEnd(side);
        return new Played(norm, san, board.getFen(), sans.size(), whiteMs, blackMs);
    }

    private Move parse(String uci) {
        if (uci == null || !uci.matches("[a-h][1-8][a-h][1-8][qrbn]?")) return null;
        Square from = Square.valueOf(uci.substring(0, 2).toUpperCase(Locale.ROOT));
        Square to = Square.valueOf(uci.substring(2, 4).toUpperCase(Locale.ROOT));
        Piece promo = Piece.NONE;
        if (uci.length() == 5) {
            PieceType t = switch (uci.charAt(4)) {
                case 'q' -> PieceType.QUEEN;
                case 'r' -> PieceType.ROOK;
                case 'b' -> PieceType.BISHOP;
                default -> PieceType.KNIGHT;
            };
            promo = Piece.make(board.getSideToMove(), t);
        }
        return new Move(from, to, promo);
    }

    private void detectEnd(PieceColor mover) {
        if (board.isMated()) outcome = Outcome.win(mover, Termination.CHECKMATE);
        else if (board.isStaleMate()) outcome = Outcome.draw(Termination.STALEMATE);
        else if (board.isInsufficientMaterial()) outcome = Outcome.draw(Termination.INSUFFICIENT_MATERIAL);
        else if (board.isRepetition()) outcome = Outcome.draw(Termination.THREEFOLD_REPETITION);
        else if (board.getHalfMoveCounter() >= 100) outcome = Outcome.draw(Termination.FIFTY_MOVE_RULE);
    }

    // ---------------------------------------------------------------- clocks

    public long remaining(PieceColor side, long now) {
        long base = side == PieceColor.WHITE ? whiteMs : blackMs;
        return side == toMove() && outcome == null ? base - (now - turnStart) : base;
    }

    public long remainingNow(PieceColor side) {
        return Math.max(0, remaining(side, clock.getAsLong()));
    }

    /** Ends the game if the side to move ran out of time. */
    public Optional<Outcome> flagFallen() {
        if (outcome != null) return Optional.empty();
        PieceColor side = toMove();
        if (remaining(side, clock.getAsLong()) > 0) return Optional.empty();
        if (side == PieceColor.WHITE) whiteMs = 0; else blackMs = 0;
        PieceColor other = side.opposite();
        outcome = canMate(other) ? Outcome.win(other, Termination.TIMEOUT)
                : Outcome.draw(Termination.TIMEOUT_INSUFFICIENT);
        return Optional.of(outcome);
    }

    /** True if `side` still has material that could ever deliver mate (pawn, rook, queen, or two minors). */
    boolean canMate(PieceColor side) {
        Side s = toSide(side);
        int minors = 0;
        for (Square sq : Square.values()) {
            if (sq == Square.NONE) continue;
            Piece p = board.getPiece(sq);
            if (p == Piece.NONE || p.getPieceSide() != s) continue;
            switch (p.getPieceType()) {
                case PAWN, ROOK, QUEEN -> { return true; }
                case BISHOP, KNIGHT -> minors++;
                default -> { }
            }
        }
        return minors >= 2;
    }

    // ---------------------------------------------------------------- other endings

    public Outcome resign(PieceColor side) {
        requireRunning();
        stopClock();
        outcome = Outcome.win(side.opposite(), Termination.RESIGNATION);
        return outcome;
    }

    public Outcome agreeDraw() {
        requireRunning();
        stopClock();
        outcome = Outcome.draw(Termination.AGREEMENT);
        return outcome;
    }

    public Outcome abandon(PieceColor leaver) {
        requireRunning();
        stopClock();
        outcome = Outcome.win(leaver.opposite(), Termination.ABANDONED);
        return outcome;
    }

    /** Freezes the running clock at its current value. */
    private void stopClock() {
        long now = clock.getAsLong();
        PieceColor side = toMove();
        long left = Math.max(0, remaining(side, now));
        if (side == PieceColor.WHITE) whiteMs = left; else blackMs = left;
        turnStart = now;
    }

    // ---------------------------------------------------------------- takeback

    /** Plies to undo so that `requester` is to move again: 1 if they moved last, else 2. 0 if impossible. */
    public int takebackPlies(PieceColor requester) {
        int n = sans.size();
        if (n == 0) return 0;
        PieceColor lastMover = n % 2 == 1 ? PieceColor.WHITE : PieceColor.BLACK;
        int plies = lastMover == requester ? 1 : 2;
        return plies <= n ? plies : 0;
    }

    /** Undoes moves; the time already used on the current turn is charged to the player on move. */
    public void undo(int plies) {
        requireRunning();
        stopClock();
        for (int i = 0; i < plies; i++) {
            board.undoMove();
            moves.removeLast();
            sans.remove(sans.size() - 1);
            ucis.remove(ucis.size() - 1);
        }
    }

    // ---------------------------------------------------------------- accessors

    private void requireRunning() {
        if (outcome != null) throw new ServiceException(ErrorCode.NOT_ALLOWED, "Oyun bitti.");
    }

    public PieceColor toMove() {
        return board.getSideToMove() == Side.WHITE ? PieceColor.WHITE : PieceColor.BLACK;
    }

    private static Side toSide(PieceColor c) {
        return c == PieceColor.WHITE ? Side.WHITE : Side.BLACK;
    }

    public PieceColor colorOf(long userId) {
        if (userId == whiteId) return PieceColor.WHITE;
        if (userId == blackId) return PieceColor.BLACK;
        return null;
    }

    public long playerId(PieceColor c) {
        return c == PieceColor.WHITE ? whiteId : blackId;
    }

    public long id() { return id; }
    public GameSettings settings() { return settings; }
    public long whiteId() { return whiteId; }
    public long blackId() { return blackId; }
    public String fen() { return board.getFen(); }
    public List<String> sans() { return List.copyOf(sans); }
    public int ply() { return sans.size(); }
    public String lastUci() { return ucis.isEmpty() ? null : ucis.get(ucis.size() - 1); }
    public Optional<Outcome> outcome() { return Optional.ofNullable(outcome); }

    /** Move text for the PGN body, e.g. "1. e4 e5 2. Nf3". */
    public String movetext() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sans.size(); i++) {
            if (i % 2 == 0) sb.append(i / 2 + 1).append(". ");
            sb.append(sans.get(i)).append(' ');
        }
        return sb.toString().trim();
    }

    /** Test hook: put the board into a given position (moves list starts from there). */
    void loadFen(String fen) {
        board.loadFromFen(fen);
        moves = new MoveList(fen);
    }
}
