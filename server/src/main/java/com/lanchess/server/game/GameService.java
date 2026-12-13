package com.lanchess.server.game;

import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.PieceColor;
import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.GameMessages.ChatSend;
import com.lanchess.common.protocol.GameMessages.ConnectionNotice;
import com.lanchess.common.protocol.GameMessages.EloChange;
import com.lanchess.common.protocol.GameMessages.GameChat;
import com.lanchess.common.protocol.GameMessages.GameEnd;
import com.lanchess.common.protocol.GameMessages.GameRef;
import com.lanchess.common.protocol.GameMessages.GameStart;
import com.lanchess.common.protocol.GameMessages.LiveGame;
import com.lanchess.common.protocol.GameMessages.LiveGames;
import com.lanchess.common.protocol.GameMessages.MovePlayed;
import com.lanchess.common.protocol.GameMessages.MoveRequest;
import com.lanchess.common.protocol.GameMessages.Offer;
import com.lanchess.common.protocol.GameMessages.OfferAnswer;
import com.lanchess.common.protocol.GameMessages.OfferKind;
import com.lanchess.common.protocol.GameMessages.OfferNotice;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.server.ServerConfig;
import com.lanchess.server.ServiceException;
import com.lanchess.server.auth.SessionManager;
import com.lanchess.server.db.GameRepository;
import com.lanchess.server.db.GameRepository.PlayerResult;
import com.lanchess.server.db.UserRecord;
import com.lanchess.server.db.UserRepository;
import com.lanchess.server.game.GameSession.Outcome;
import com.lanchess.server.game.GameSession.Played;
import com.lanchess.server.lobby.LobbyService;
import com.lanchess.server.match.GameStarter;
import com.lanchess.server.net.ClientConnection;
import com.lanchess.server.net.ServerEventLoop;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Running games: moves, clocks, offers, resignation, disconnect grace, and the end-of-game write. */
public final class GameService implements GameStarter {
    private static final Logger LOG = Logger.getLogger(GameService.class.getName());
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int CHAT_MAX_LEN = 300;

    /** Per-game state that is about connections and timers rather than chess. */
    private static final class Live {
        final GameSession game;
        ScheduledFuture<?> flagTimer;
        final Map<Long, ScheduledFuture<?>> graceTimers = new HashMap<>();
        PieceColor drawOfferBy;
        PieceColor takebackOfferBy;
        final Set<Long> spectators = new LinkedHashSet<>();

        Live(GameSession game) {
            this.game = game;
        }
    }

    private final ServerConfig config;
    private final ServerEventLoop loop;
    private final SessionManager sessions;
    private final UserRepository users;
    private final GameRepository gamesRepo;
    private final LobbyService lobby;
    private final Map<Long, Live> active = new HashMap<>();
    private final Map<Long, Long> gameOfUser = new HashMap<>();
    /** spectator user id -> game id */
    private final Map<Long, Long> watching = new HashMap<>();

    /** A finished game whose players may still agree on a rematch. */
    private record Rematch(GameSettings settings, long whiteId, long blackId, Long offeredBy) {
        Rematch offered(long by) {
            return new Rematch(settings, whiteId, blackId, by);
        }

        boolean involves(long userId) {
            return userId == whiteId || userId == blackId;
        }

        long other(long userId) {
            return userId == whiteId ? blackId : whiteId;
        }
    }

    private final Map<Long, Rematch> rematches = new HashMap<>();

    public GameService(ServerConfig config, ServerEventLoop loop, SessionManager sessions, UserRepository users,
                       GameRepository gamesRepo, LobbyService lobby) {
        this.config = config;
        this.loop = loop;
        this.sessions = sessions;
        this.users = users;
        this.gamesRepo = gamesRepo;
        this.lobby = lobby;
    }

    // ---------------------------------------------------------------- start / resume

    @Override
    public void start(GameSettings settings, long hostId, long opponentId) {
        boolean hostWhite = switch (settings.effectiveColor()) {
            case WHITE -> true;
            case BLACK -> false;
            case RANDOM -> RANDOM.nextBoolean();
        };
        startWithColors(settings, hostWhite ? hostId : opponentId, hostWhite ? opponentId : hostId);
    }

    /** Also used for rematches, where colours are decided by the caller. */
    public void startWithColors(GameSettings settings, long whiteId, long blackId) {
        long id;
        try {
            id = gamesRepo.insertGame(whiteId, blackId, settings, System.currentTimeMillis());
        } catch (SQLException e) {
            throw new IllegalStateException("Could not create game", e);
        }
        Live live = new Live(new GameSession(id, settings, whiteId, blackId, System::currentTimeMillis));
        active.put(id, live);
        stopWatching(whiteId);
        stopWatching(blackId);
        gameOfUser.put(whiteId, id);
        gameOfUser.put(blackId, id);
        lobby.setStatus(whiteId, PlayerStatus.IN_GAME);
        lobby.setStatus(blackId, PlayerStatus.IN_GAME);
        sendTo(whiteId, Message.of(MsgType.GAME_START, state(live, false)));
        sendTo(blackId, Message.of(MsgType.GAME_START, state(live, false)));
        armFlag(live);
        LOG.info("Game " + id + " started");
    }

    /** A player logged back in: cancel their grace timer and send them the board. */
    public void onUserReturned(long userId) {
        Long gameId = gameOfUser.get(userId);
        if (gameId == null) return;
        Live live = active.get(gameId);
        ScheduledFuture<?> t = live.graceTimers.remove(userId);
        if (t != null) t.cancel(false);
        lobby.setStatus(userId, PlayerStatus.IN_GAME);
        sendTo(userId, Message.of(MsgType.GAME_START, state(live, true)));
        long other = opponent(live, userId);
        sendTo(other, Message.of(MsgType.GAME_CONNECTION,
                new ConnectionNotice(gameId, username(userId), true, 0)));
    }

    /** A player logged out or dropped: they have disconnectGraceSec to come back. The clock keeps running. */
    public void onUserLeft(long userId) {
        stopWatching(userId);
        rematches.values().removeIf(r -> r.involves(userId));
        Long gameId = gameOfUser.get(userId);
        if (gameId == null) return;
        Live live = active.get(gameId);
        int grace = config.disconnectGraceSec();
        live.graceTimers.put(userId, loop.schedule(() -> abandonIfAway(gameId, userId), grace, TimeUnit.SECONDS));
        sendTo(opponent(live, userId), Message.of(MsgType.GAME_CONNECTION,
                new ConnectionNotice(gameId, username(userId), false, grace)));
    }

    private void abandonIfAway(long gameId, long userId) {
        Live live = active.get(gameId);
        if (live == null || sessions.isOnline(userId)) return;
        finish(live, live.game.abandon(live.game.colorOf(userId)));
    }

    public boolean isPlaying(long userId) {
        return gameOfUser.containsKey(userId);
    }

    // ---------------------------------------------------------------- handlers

    public void onMove(ClientConnection conn, Message msg) {
        MoveRequest req = msg.payloadAs(MoveRequest.class);
        Live live = myGame(conn, req.gameId());
        GameSession g = live.game;
        if (flagCheck(live)) {
            conn.send(Message.reply(msg, MsgType.OK, null));
            return;
        }
        Played p = g.move(g.colorOf(conn.userId()), req.uci());
        conn.send(Message.reply(msg, MsgType.OK, null));
        try {
            gamesRepo.insertMove(g.id(), p.ply(), p.uci(), p.san(), p.fen(), p.whiteMs(), p.blackMs(),
                    System.currentTimeMillis());
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "Could not store move", e);
        }
        // a pending offer lapses once a move is made
        dropOffers(live);
        broadcast(live, Message.of(MsgType.GAME_MOVED, new MovePlayed(g.id(), p.uci(), p.san(), p.fen(), p.ply(),
                p.whiteMs(), p.blackMs(), false, null)));
        g.outcome().ifPresentOrElse(o -> finish(live, o), () -> armFlag(live));
    }

    public void onResign(ClientConnection conn, Message msg) {
        Live live = myGame(conn, msg.payloadAs(GameRef.class).gameId());
        conn.send(Message.reply(msg, MsgType.OK, null));
        if (flagCheck(live)) return;
        finish(live, live.game.resign(live.game.colorOf(conn.userId())));
    }

    public void onOffer(ClientConnection conn, Message msg) {
        Offer o = msg.payloadAs(Offer.class);
        if (o.kind() == OfferKind.REMATCH) {
            offerRematch(conn, msg, o.gameId());
            return;
        }
        Live live = myGame(conn, o.gameId());
        GameSession g = live.game;
        PieceColor me = g.colorOf(conn.userId());
        if (o.kind() == OfferKind.DRAW) {
            if (!g.settings().allowDrawOffers()) throw notAllowed("Bu oyunda beraberlik teklifi kapalı.");
            if (live.drawOfferBy != null) throw notAllowed("Zaten bekleyen bir beraberlik teklifi var.");
            live.drawOfferBy = me;
        } else {
            if (!g.settings().allowTakeback()) throw notAllowed("Bu oyunda geri alma kapalı.");
            if (g.takebackPlies(me) == 0) throw notAllowed("Geri alınacak hamlen yok.");
            if (live.takebackOfferBy != null) throw notAllowed("Zaten bekleyen bir geri alma isteği var.");
            live.takebackOfferBy = me;
        }
        conn.send(Message.reply(msg, MsgType.OK, null));
        sendTo(opponent(live, conn.userId()), Message.of(MsgType.GAME_OFFER_NOTICE,
                new OfferNotice(g.id(), o.kind(), username(conn.userId()), false, false)));
    }

    public void onOfferAnswer(ClientConnection conn, Message msg) {
        OfferAnswer a = msg.payloadAs(OfferAnswer.class);
        if (a.kind() == OfferKind.REMATCH) {
            answerRematch(conn, msg, a);
            return;
        }
        Live live = myGame(conn, a.gameId());
        GameSession g = live.game;
        PieceColor me = g.colorOf(conn.userId());
        PieceColor offeredBy = a.kind() == OfferKind.DRAW ? live.drawOfferBy : live.takebackOfferBy;
        if (offeredBy == null || offeredBy == me) throw notAllowed("Cevaplanacak bir teklif yok.");
        if (a.kind() == OfferKind.DRAW) live.drawOfferBy = null;
        else live.takebackOfferBy = null;
        conn.send(Message.reply(msg, MsgType.OK, null));
        sendTo(g.playerId(offeredBy), Message.of(MsgType.GAME_OFFER_NOTICE,
                new OfferNotice(g.id(), a.kind(), username(conn.userId()), true, a.accept())));
        if (!a.accept() || flagCheck(live)) return;

        if (a.kind() == OfferKind.DRAW) {
            finish(live, g.agreeDraw());
        } else {
            int plies = g.takebackPlies(offeredBy);
            if (plies == 0) return;
            g.undo(plies);
            dropOffers(live);
            try {
                gamesRepo.deleteMovesFrom(g.id(), g.ply() + 1);
            } catch (SQLException e) {
                LOG.log(Level.WARNING, "Could not delete moves", e);
            }
            broadcast(live, Message.of(MsgType.GAME_MOVED, new MovePlayed(g.id(), g.lastUci(), null, g.fen(),
                    g.ply(), g.remainingNow(PieceColor.WHITE), g.remainingNow(PieceColor.BLACK), true, g.sans())));
            armFlag(live);
        }
    }

    /** Players talk to each other (if the game allows chat); spectators have their own channel. */
    public void onChat(ClientConnection conn, Message msg) {
        ChatSend c = msg.payloadAs(ChatSend.class);
        String text = c.text() == null ? "" : c.text().strip();
        if (text.isEmpty() || text.length() > CHAT_MAX_LEN) throw notAllowed("Mesaj 1-" + CHAT_MAX_LEN + " karakter olmalı.");
        Long watched = watching.get(conn.userId());
        if (watched != null && watched == c.gameId() && active.containsKey(watched)) {
            Live live = active.get(watched);
            conn.send(Message.reply(msg, MsgType.OK, null));
            Message m = Message.of(MsgType.GAME_CHAT,
                    new GameChat(live.game.id(), username(conn.userId()), text, System.currentTimeMillis(), true));
            live.spectators.forEach(uid -> sendTo(uid, m));
            return;
        }
        Live live = myGame(conn, c.gameId());
        if (!live.game.settings().allowChat()) throw notAllowed("Bu oyunda sohbet kapalı.");
        conn.send(Message.reply(msg, MsgType.OK, null));
        Message m = Message.of(MsgType.GAME_CHAT,
                new GameChat(live.game.id(), username(conn.userId()), text, System.currentTimeMillis(), false));
        sendTo(live.game.whiteId(), m);
        sendTo(live.game.blackId(), m);
    }

    // ---------------------------------------------------------------- spectating

    public void onLiveGames(ClientConnection conn, Message msg) {
        List<LiveGame> list = new ArrayList<>();
        for (Live live : active.values()) {
            GameSession g = live.game;
            if (!g.settings().allowSpectators()) continue;
            list.add(new LiveGame(g.id(), info(g.whiteId()), info(g.blackId()), g.settings(), g.ply(),
                    live.spectators.size()));
        }
        conn.send(Message.reply(msg, MsgType.LIVE_GAMES, new LiveGames(list)));
    }

    public void onSpectateStart(ClientConnection conn, Message msg) {
        long gameId = msg.payloadAs(GameRef.class).gameId();
        Live live = active.get(gameId);
        if (live == null) throw new ServiceException(ErrorCode.NOT_FOUND, "Bu oyun bitti.");
        if (!live.game.settings().allowSpectators()) throw notAllowed("Bu oyunda izleyiciye izin verilmiyor.");
        if (isPlaying(conn.userId())) throw notAllowed("Oyundayken başka oyun izleyemezsin.");
        stopWatching(conn.userId());
        live.spectators.add(conn.userId());
        watching.put(conn.userId(), gameId);
        GameStart st = state(live, false);
        conn.send(Message.reply(msg, MsgType.GAME_START, new GameStart(st.gameId(), st.white(), st.black(),
                st.settings(), st.fen(), st.sanMoves(), st.lastMoveUci(), st.whiteMs(), st.blackMs(), false, true)));
    }

    public void onSpectateStop(ClientConnection conn, Message msg) {
        stopWatching(conn.userId());
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    private void stopWatching(long userId) {
        Long gameId = watching.remove(userId);
        if (gameId != null && active.containsKey(gameId)) active.get(gameId).spectators.remove(userId);
    }

    // ---------------------------------------------------------------- rematch

    private void offerRematch(ClientConnection conn, Message msg, long gameId) {
        long me = conn.userId();
        Rematch r = rematches.get(gameId);
        if (r == null || !r.involves(me)) throw notAllowed("Bu oyun için rövanş artık mümkün değil.");
        if (r.offeredBy() != null) throw notAllowed("Zaten bekleyen bir rövanş teklifi var.");
        long other = r.other(me);
        if (!lobby.statusOf(me).isFree() || !lobby.statusOf(other).isFree()) {
            throw new ServiceException(ErrorCode.BUSY, "Rakibin şu anda müsait değil.");
        }
        rematches.put(gameId, r.offered(me));
        conn.send(Message.reply(msg, MsgType.OK, null));
        sendTo(other, Message.of(MsgType.GAME_OFFER_NOTICE,
                new OfferNotice(gameId, OfferKind.REMATCH, username(me), false, false)));
    }

    private void answerRematch(ClientConnection conn, Message msg, OfferAnswer a) {
        long me = conn.userId();
        Rematch r = rematches.get(a.gameId());
        if (r == null || r.offeredBy() == null || r.offeredBy() == me || !r.involves(me)) {
            throw notAllowed("Cevaplanacak bir rövanş teklifi yok.");
        }
        long offerer = r.offeredBy();
        rematches.remove(a.gameId());
        if (a.accept() && (!lobby.statusOf(me).isFree() || !lobby.statusOf(offerer).isFree())) {
            throw new ServiceException(ErrorCode.BUSY, "Rakibin artık müsait değil.");
        }
        conn.send(Message.reply(msg, MsgType.OK, null));
        sendTo(offerer, Message.of(MsgType.GAME_OFFER_NOTICE,
                new OfferNotice(a.gameId(), OfferKind.REMATCH, username(me), true, a.accept())));
        if (!a.accept()) return;
        rematchStarter.accept(new long[]{me, offerer});
        // casual: colours swap; rated: colours are random again
        long white = r.settings().rated() ? (RANDOM.nextBoolean() ? r.whiteId() : r.blackId()) : r.blackId();
        long black = white == r.whiteId() ? r.blackId() : r.whiteId();
        startWithColors(r.settings(), white, black);
    }

    /** Lets matchmaking drop the players' open invitations before the rematch starts. */
    private java.util.function.Consumer<long[]> rematchStarter = ids -> {};

    public void setRematchStarter(java.util.function.Consumer<long[]> hook) {
        this.rematchStarter = hook;
    }

    // ---------------------------------------------------------------- clocks

    /** Schedules a check for the moment the side to move would run out of time. */
    private void armFlag(Live live) {
        if (live.flagTimer != null) live.flagTimer.cancel(false);
        GameSession g = live.game;
        long ms = g.remainingNow(g.toMove()) + 20;
        live.flagTimer = loop.schedule(() -> flagCheck(live), ms, TimeUnit.MILLISECONDS);
    }

    /** @return true if the game ended on time (and was finished). */
    private boolean flagCheck(Live live) {
        if (!active.containsKey(live.game.id())) return true;
        var o = live.game.flagFallen();
        o.ifPresent(outcome -> finish(live, outcome));
        return o.isPresent();
    }

    // ---------------------------------------------------------------- finishing

    private void finish(Live live, Outcome o) {
        GameSession g = live.game;
        if (active.remove(g.id()) == null) return;
        if (live.flagTimer != null) live.flagTimer.cancel(false);
        live.graceTimers.values().forEach(t -> t.cancel(false));
        gameOfUser.remove(g.whiteId());
        gameOfUser.remove(g.blackId());

        EloChange elo = null;
        try {
            UserRecord w = users.findById(g.whiteId()).orElseThrow();
            UserRecord b = users.findById(g.blackId()).orElseThrow();
            double ws = o.winner() == null ? 0.5 : o.winner() == PieceColor.WHITE ? 1 : 0;
            int wNew = w.elo();
            int bNew = b.elo();
            boolean rated = g.settings().rated();
            if (rated) {
                wNew = EloService.newRating(w.elo(), b.elo(), ws, EloService.kFactor(w));
                bNew = EloService.newRating(b.elo(), w.elo(), 1 - ws, EloService.kFactor(b));
                elo = new EloChange(w.elo(), wNew, b.elo(), bNew);
            }
            gamesRepo.finishGame(g.id(), o.result(), o.termination().name(), pgn(g, w, b, o),
                    System.currentTimeMillis(),
                    new PlayerResult(w.id(), w.elo(), wNew, rated, ws),
                    new PlayerResult(b.id(), b.elo(), bNew, rated, 1 - ws));
            elo = hideUnranked(elo, g);
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Could not store result of game " + g.id(), e);
        }
        broadcast(live, Message.of(MsgType.GAME_END, new GameEnd(g.id(), o.result(), o.winner(), o.termination(), elo)));
        live.spectators.forEach(watching::remove);
        rematches.put(g.id(), new Rematch(g.settings(), g.whiteId(), g.blackId(), null));
        for (long uid : new long[]{g.whiteId(), g.blackId()}) {
            if (sessions.isOnline(uid)) lobby.setStatus(uid, PlayerStatus.IDLE);
            lobby.publish(uid); // stats changed
        }
        LOG.info("Game " + g.id() + " ended " + o.result() + " by " + o.termination());
    }

    /** Placement players' ratings stay hidden until they are ranked, so don't reveal them in the result either. */
    private EloChange hideUnranked(EloChange elo, GameSession g) throws SQLException {
        if (elo == null) return null;
        boolean wRanked = users.findById(g.whiteId()).map(UserRecord::ranked).orElse(false);
        boolean bRanked = users.findById(g.blackId()).map(UserRecord::ranked).orElse(false);
        if (wRanked && bRanked) return elo;
        return new EloChange(wRanked ? elo.whiteBefore() : 0, wRanked ? elo.whiteAfter() : 0,
                bRanked ? elo.blackBefore() : 0, bRanked ? elo.blackAfter() : 0);
    }

    private static String pgn(GameSession g, UserRecord w, UserRecord b, Outcome o) {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd"));
        return "[Event \"Chess 2.0 " + (g.settings().rated() ? "Rated" : "Casual") + " " + g.settings().timeLabel() + "\"]\n"
                + "[Site \"LAN\"]\n"
                + "[Date \"" + date + "\"]\n"
                + "[White \"" + w.username() + "\"]\n"
                + "[Black \"" + b.username() + "\"]\n"
                + "[Result \"" + o.result() + "\"]\n"
                + "[TimeControl \"" + g.settings().baseSec() + "+" + g.settings().incSec() + "\"]\n"
                + "[Termination \"" + o.termination().name() + "\"]\n\n"
                + g.movetext() + " " + o.result() + "\n";
    }

    // ---------------------------------------------------------------- helpers

    private GameStart state(Live live, boolean resumed) {
        GameSession g = live.game;
        return new GameStart(g.id(), info(g.whiteId()), info(g.blackId()), g.settings(), g.fen(), g.sans(),
                g.lastUci(), g.remainingNow(PieceColor.WHITE), g.remainingNow(PieceColor.BLACK), resumed, false);
    }

    private void dropOffers(Live live) {
        live.drawOfferBy = null;
        live.takebackOfferBy = null;
    }

    private Live myGame(ClientConnection conn, long gameId) {
        Long mine = gameOfUser.get(conn.userId());
        Live live = mine == null ? null : active.get(mine);
        if (live == null || live.game.id() != gameId) {
            throw new ServiceException(ErrorCode.NOT_FOUND, "Bu oyun bitti ya da senin değil.");
        }
        return live;
    }

    private static long opponent(Live live, long userId) {
        return live.game.whiteId() == userId ? live.game.blackId() : live.game.whiteId();
    }

    /** Players and spectators. */
    private void broadcast(Live live, Message m) {
        sendTo(live.game.whiteId(), m);
        sendTo(live.game.blackId(), m);
        live.spectators.forEach(uid -> sendTo(uid, m));
    }

    private void sendTo(long userId, Message m) {
        sessions.connectionOf(userId).ifPresent(c -> c.send(m));
    }

    private UserInfo info(long userId) {
        try {
            return lobby.info(users.findById(userId).orElseThrow());
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private String username(long userId) {
        try {
            return users.findById(userId).map(UserRecord::username).orElse("?");
        } catch (SQLException e) {
            return "?";
        }
    }

    private static ServiceException notAllowed(String text) {
        return new ServiceException(ErrorCode.NOT_ALLOWED, text);
    }
}
