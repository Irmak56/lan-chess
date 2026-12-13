package com.lanchess.common.protocol;

import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.PieceColor;
import com.lanchess.common.model.Termination;
import com.lanchess.common.model.UserInfo;

import java.util.List;

/** Payloads of in-game messages. */
public final class GameMessages {
    private GameMessages() {}

    /**
     * Full state of a running game. Sent at the start, when a player reconnects and to new spectators.
     * Clocks are the remaining time at the moment the server sent this; the side to move is ticking.
     */
    public record GameStart(
            long gameId,
            UserInfo white,
            UserInfo black,
            GameSettings settings,
            String fen,
            List<String> sanMoves,
            String lastMoveUci,
            long whiteMs,
            long blackMs,
            boolean resumed,
            boolean spectator) {}

    public record GameRef(long gameId) {}

    public record MoveRequest(long gameId, String uci) {}

    /** Push after every accepted move (and after a takeback, with undone == true). */
    public record MovePlayed(long gameId, String uci, String san, String fen, int ply,
                             long whiteMs, long blackMs, boolean undone, List<String> sanMoves) {}

    /** Elo before/after, null for casual games. */
    public record EloChange(int whiteBefore, int whiteAfter, int blackBefore, int blackAfter) {}

    /** winner null = draw. */
    public record GameEnd(long gameId, String result, PieceColor winner, Termination termination, EloChange elo) {}

    /** REMATCH is offered after the game ended; accepting it starts a new game with colours swapped. */
    public enum OfferKind { DRAW, TAKEBACK, REMATCH }

    public record Offer(long gameId, OfferKind kind) {}

    public record OfferAnswer(long gameId, OfferKind kind, boolean accept) {}

    /** Push to the other side: offer made / answered / dropped (answered=false, accepted=false when it lapsed). */
    public record OfferNotice(long gameId, OfferKind kind, String from, boolean answered, boolean accepted) {}

    public record ConnectionNotice(long gameId, String username, boolean connected, int graceSec) {}

    public record ChatSend(long gameId, String text) {}

    public record GameChat(long gameId, String from, String text, long at, boolean spectatorChannel) {}

    /** A running game as listed for spectators. */
    public record LiveGame(long gameId, UserInfo white, UserInfo black, GameSettings settings,
                           int ply, int spectators) {}

    public record LiveGames(List<LiveGame> games) {}
}
