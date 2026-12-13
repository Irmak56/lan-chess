package com.lanchess.server.match;

import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.Invitation;
import com.lanchess.common.model.OpenGame;
import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.GameLobbyMessages.Challenge;
import com.lanchess.common.protocol.GameLobbyMessages.CreateGame;
import com.lanchess.common.protocol.GameLobbyMessages.GameRef;
import com.lanchess.common.protocol.GameLobbyMessages.InviteDecision;
import com.lanchess.common.protocol.GameLobbyMessages.InviteReceived;
import com.lanchess.common.protocol.GameLobbyMessages.InviteRemoved;
import com.lanchess.common.protocol.GameLobbyMessages.InviteWithdrawn;
import com.lanchess.common.protocol.GameLobbyMessages.OpenGameAdded;
import com.lanchess.common.protocol.GameLobbyMessages.OpenGameRemoved;
import com.lanchess.common.protocol.GameLobbyMessages.RemovalReason;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.server.ServerConfig;
import com.lanchess.server.ServiceException;
import com.lanchess.server.auth.SessionManager;
import com.lanchess.server.db.UserRecord;
import com.lanchess.server.db.UserRepository;
import com.lanchess.server.lobby.LobbyService;
import com.lanchess.server.net.ClientConnection;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Open games, invitations and direct challenges. Event-loop only, so every operation sees a
 * consistent state: e.g. a host accepting an invitation that was just withdrawn gets NOT_FOUND.
 */
public final class MatchmakingService {
    private final ServerConfig config;
    private final SessionManager sessions;
    private final UserRepository users;
    private final LobbyService lobby;
    private final GameStarter starter;

    private final AtomicLong ids = new AtomicLong();
    private final Map<Long, OpenGame> games = new LinkedHashMap<>();
    /** host user id -> open game id */
    private final Map<Long, Long> hostedBy = new HashMap<>();
    /** game id -> (inviting user id -> invitation), in arrival order */
    private final Map<Long, LinkedHashMap<Long, Invitation>> invites = new HashMap<>();
    /** user id -> game ids they invited to */
    private final Map<Long, Set<Long>> invitedBy = new HashMap<>();

    public MatchmakingService(ServerConfig config, SessionManager sessions, UserRepository users,
                              LobbyService lobby, GameStarter starter) {
        this.config = config;
        this.sessions = sessions;
        this.users = users;
        this.lobby = lobby;
        this.starter = starter;
    }

    // ---------------------------------------------------------------- handlers

    public void onOpen(ClientConnection conn, Message msg) throws SQLException {
        GameSettings s = msg.payloadAs(CreateGame.class).settings();
        OpenGame g = open(conn.userId(), s, null);
        conn.send(Message.reply(msg, MsgType.GAME_OPENED, new OpenGameAdded(g)));
    }

    public void onCancel(ClientConnection conn, Message msg) {
        long gameId = msg.payloadAs(GameRef.class).gameId();
        OpenGame g = hostedGame(conn.userId(), gameId);
        close(g, RemovalReason.HOST_CANCELLED);
        lobby.setStatus(conn.userId(), PlayerStatus.IDLE);
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    public void onInvite(ClientConnection conn, Message msg) throws SQLException {
        long me = conn.userId();
        OpenGame g = existing(msg.payloadAs(GameRef.class).gameId());
        if (g.isChallenge()) throw notFound();
        if (g.host().id() == me) throw new ServiceException(ErrorCode.NOT_ALLOWED, "Kendi oyununa davet atamazsın.");
        requireFree(me);
        Map<Long, Invitation> list = invites.get(g.id());
        if (list.containsKey(me)) throw new ServiceException(ErrorCode.NOT_ALLOWED, "Bu oyuna zaten davet attın.");
        UserRecord meRec = user(me);
        if (!Eligibility.canPlay(meRec, user(g.host().id()), config.eloRange())) {
            throw new ServiceException(ErrorCode.NOT_ELIGIBLE,
                    "Bu oyunun sahibi senin elo aralığında değil (±" + config.eloRange() + ").");
        }
        Invitation inv = new Invitation(g.id(), lobby.info(meRec), System.currentTimeMillis());
        list.put(me, inv);
        invitedBy.computeIfAbsent(me, k -> new LinkedHashSet<>()).add(g.id());
        sendTo(g.host().id(), Message.of(MsgType.INVITE_RECEIVED, new InviteReceived(inv)));
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    public void onWithdraw(ClientConnection conn, Message msg) {
        long gameId = msg.payloadAs(GameRef.class).gameId();
        if (!removeInvite(gameId, conn.userId(), RemovalReason.WITHDRAWN, false)) throw notFound();
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    public void onReject(ClientConnection conn, Message msg) {
        InviteDecision d = msg.payloadAs(InviteDecision.class);
        hostedGame(conn.userId(), d.gameId());
        if (!removeInvite(d.gameId(), d.userId(), RemovalReason.REJECTED, true)) throw notFound();
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    public void onAccept(ClientConnection conn, Message msg) {
        InviteDecision d = msg.payloadAs(InviteDecision.class);
        OpenGame g = hostedGame(conn.userId(), d.gameId());
        Map<Long, Invitation> list = invites.get(g.id());
        if (!list.containsKey(d.userId())) {
            throw new ServiceException(ErrorCode.NOT_FOUND, "Bu oyuncu artık müsait değil, davet listesi güncellendi.");
        }
        list.remove(d.userId());
        detach(d.userId(), g.id());
        conn.send(Message.reply(msg, MsgType.OK, null));
        begin(g, d.userId());
    }

    public void onChallenge(ClientConnection conn, Message msg) throws SQLException {
        Challenge c = msg.payloadAs(Challenge.class);
        long me = conn.userId();
        if (c.targetUserId() == me) throw new ServiceException(ErrorCode.NOT_ALLOWED, "Kendine meydan okuyamazsın.");
        if (!lobby.statusOf(c.targetUserId()).isFree()) {
            throw new ServiceException(ErrorCode.BUSY, "Bu oyuncu şu anda müsait değil.");
        }
        if (c.settings() != null && c.settings().rated()
                && !Eligibility.canPlay(user(me), user(c.targetUserId()), config.eloRange())) {
            throw new ServiceException(ErrorCode.NOT_ELIGIBLE,
                    "Rated meydan okuma için elo farkı en fazla " + config.eloRange() + " olabilir.");
        }
        OpenGame g = open(me, c.settings(), c.targetUserId());
        conn.send(Message.reply(msg, MsgType.GAME_OPENED, new OpenGameAdded(g)));
    }

    public void onChallengeAccept(ClientConnection conn, Message msg) {
        OpenGame g = challengeTo(conn.userId(), msg.payloadAs(GameRef.class).gameId());
        requireFree(conn.userId());
        conn.send(Message.reply(msg, MsgType.OK, null));
        begin(g, conn.userId());
    }

    public void onChallengeDecline(ClientConnection conn, Message msg) {
        OpenGame g = challengeTo(conn.userId(), msg.payloadAs(GameRef.class).gameId());
        close(g, RemovalReason.DECLINED);
        lobby.setStatus(g.host().id(), PlayerStatus.IDLE);
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    /** The player logged out or lost the connection: cancel their game, drop their invitations. */
    public void onUserLeft(long userId) {
        Long hosted = hostedBy.get(userId);
        if (hosted != null) close(games.get(hosted), RemovalReason.DISCONNECTED);
        withdrawAll(userId, RemovalReason.DISCONNECTED);
        cancelChallengesTo(userId, RemovalReason.DISCONNECTED);
    }

    /** A player is about to start a game outside matchmaking (rematch): drop their invitations and challenges. */
    public void clearFor(long userId) {
        withdrawAll(userId, RemovalReason.PLAYER_BUSY);
        cancelChallengesTo(userId, RemovalReason.PLAYER_BUSY);
    }

    // ---------------------------------------------------------------- snapshot for LOBBY_GET

    public record View(List<OpenGame> openGames, List<OpenGame> challengesToMe, OpenGame myGame,
                       List<Invitation> invitationsToMyGame, List<Long> myInvitedGameIds) {}

    public View viewFor(long userId) {
        List<OpenGame> open = new ArrayList<>();
        List<OpenGame> challenges = new ArrayList<>();
        for (OpenGame g : games.values()) {
            if (!g.isChallenge()) open.add(g);
            else if (g.challengeTargetId() == userId) challenges.add(g);
        }
        Long mine = hostedBy.get(userId);
        OpenGame myGame = mine == null ? null : games.get(mine);
        List<Invitation> toMine = mine == null ? List.of() : List.copyOf(invites.get(mine).values());
        List<Long> invited = List.copyOf(invitedBy.getOrDefault(userId, Set.of()));
        return new View(open, challenges, myGame, toMine, invited);
    }

    public boolean hasOpenGame(long userId) {
        return hostedBy.containsKey(userId);
    }

    // ---------------------------------------------------------------- internals

    private OpenGame open(long hostId, GameSettings s, Long targetId) throws SQLException {
        validate(s);
        requireFree(hostId);
        // opening a game makes the host busy: their pending invitations and incoming challenges go away
        withdrawAll(hostId, RemovalReason.PLAYER_BUSY);
        cancelChallengesTo(hostId, RemovalReason.PLAYER_BUSY);

        lobby.setStatus(hostId, PlayerStatus.WAITING);
        OpenGame g = new OpenGame(ids.incrementAndGet(), lobby.info(user(hostId)), s, targetId,
                System.currentTimeMillis());
        games.put(g.id(), g);
        hostedBy.put(hostId, g.id());
        invites.put(g.id(), new LinkedHashMap<>());
        Message added = Message.of(MsgType.OPEN_GAME_ADDED, new OpenGameAdded(g));
        if (g.isChallenge()) sendTo(targetId, added);
        else lobby.broadcast(added);
        return g;
    }

    /** Matched: close the open game, free everyone else, start the real game. */
    private void begin(OpenGame g, long opponentId) {
        long hostId = g.host().id();
        close(g, RemovalReason.GAME_STARTED_WITH_OTHER);
        withdrawAll(opponentId, RemovalReason.PLAYER_BUSY);
        cancelChallengesTo(opponentId, RemovalReason.PLAYER_BUSY);
        cancelChallengesTo(hostId, RemovalReason.PLAYER_BUSY);
        starter.start(g.settings(), hostId, opponentId);
    }

    /** Removes an open game and tells every remaining invitee, the lobby and the host. */
    private void close(OpenGame g, RemovalReason reason) {
        games.remove(g.id());
        hostedBy.remove(g.host().id());
        Map<Long, Invitation> list = invites.remove(g.id());
        if (list != null) {
            for (Long userId : list.keySet()) {
                detach(userId, g.id());
                sendTo(userId, Message.of(MsgType.INVITE_REMOVED,
                        new InviteRemoved(g.id(), g.host().username(), reason)));
            }
        }
        Message removed = Message.of(MsgType.OPEN_GAME_REMOVED, new OpenGameRemoved(g.id(), reason));
        if (g.isChallenge()) {
            sendTo(g.challengeTargetId(), removed);
            sendTo(g.host().id(), removed);
        } else {
            lobby.broadcast(removed);
        }
    }

    /**
     * Drops one invitation and notifies both sides.
     * @param byHost true if the host removed it (rejected), false if the inviter withdrew
     */
    private boolean removeInvite(long gameId, long userId, RemovalReason reason, boolean byHost) {
        Map<Long, Invitation> list = invites.get(gameId);
        if (list == null || list.remove(userId) == null) return false;
        detach(userId, gameId);
        OpenGame g = games.get(gameId);
        String name = username(userId);
        sendTo(g.host().id(), Message.of(MsgType.INVITE_WITHDRAWN, new InviteWithdrawn(gameId, userId, name, reason)));
        if (byHost || reason != RemovalReason.WITHDRAWN) {
            sendTo(userId, Message.of(MsgType.INVITE_REMOVED, new InviteRemoved(gameId, g.host().username(), reason)));
        }
        return true;
    }

    private void withdrawAll(long userId, RemovalReason reason) {
        for (Long gameId : List.copyOf(invitedBy.getOrDefault(userId, Set.of()))) {
            removeInvite(gameId, userId, reason, false);
        }
    }

    private void cancelChallengesTo(long userId, RemovalReason reason) {
        for (OpenGame g : List.copyOf(games.values())) {
            if (g.isChallenge() && g.challengeTargetId() == userId) {
                close(g, reason);
                lobby.setStatus(g.host().id(), PlayerStatus.IDLE);
            }
        }
    }

    private void detach(long userId, long gameId) {
        Set<Long> set = invitedBy.get(userId);
        if (set != null) {
            set.remove(gameId);
            if (set.isEmpty()) invitedBy.remove(userId);
        }
    }

    private static void validate(GameSettings s) {
        if (s == null || s.color() == null
                || s.baseSec() < GameSettings.MIN_BASE_SEC || s.baseSec() > GameSettings.MAX_BASE_SEC
                || s.incSec() < 0 || s.incSec() > GameSettings.MAX_INC_SEC) {
            throw new ServiceException(ErrorCode.INVALID_SETTINGS,
                    "Süre 30 sn ile 3 saat, ek süre 0-180 sn arasında olmalı.");
        }
    }

    private void requireFree(long userId) {
        if (!lobby.statusOf(userId).isFree()) {
            throw new ServiceException(ErrorCode.BUSY,
                    "Açık bir oyunun varken ya da oyundayken bunu yapamazsın.");
        }
    }

    private OpenGame existing(long gameId) {
        OpenGame g = games.get(gameId);
        if (g == null) throw notFound();
        return g;
    }

    private OpenGame hostedGame(long userId, long gameId) {
        OpenGame g = existing(gameId);
        if (g.host().id() != userId) throw new ServiceException(ErrorCode.NOT_ALLOWED, "Bu oyun senin değil.");
        return g;
    }

    private OpenGame challengeTo(long userId, long gameId) {
        OpenGame g = existing(gameId);
        if (!g.isChallenge() || g.challengeTargetId() != userId) throw notFound();
        return g;
    }

    private static ServiceException notFound() {
        return new ServiceException(ErrorCode.NOT_FOUND, "Bu oyun ya da davet artık yok.");
    }

    private UserRecord user(long id) throws SQLException {
        return users.findById(id).orElseThrow(() -> notFound());
    }

    private String username(long id) {
        try {
            return users.findById(id).map(UserRecord::username).orElse("?");
        } catch (SQLException e) {
            return "?";
        }
    }

    private void sendTo(long userId, Message m) {
        sessions.connectionOf(userId).ifPresent(c -> c.send(m));
    }

    /** Test/diagnostic helper. */
    Set<Long> openGameIds() {
        return new HashSet<>(games.keySet());
    }
}
