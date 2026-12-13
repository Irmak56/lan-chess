package com.lanchess.server.lobby;

import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.LobbyMessages.ChatLine;
import com.lanchess.common.protocol.LobbyMessages.ChatSend;
import com.lanchess.common.protocol.LobbyMessages.PlayerUpdate;
import com.lanchess.common.protocol.LobbyMessages.Snapshot;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.server.ServerConfig;
import com.lanchess.server.ServiceException;
import com.lanchess.server.auth.SessionManager;
import com.lanchess.server.db.UserRecord;
import com.lanchess.server.db.UserRepository;
import com.lanchess.server.match.MatchmakingService;
import com.lanchess.server.net.ClientConnection;
import com.lanchess.server.net.ServerEventLoop;

import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Who is online and in which state, plus lobby chat. Event-loop only. */
public final class LobbyService {
    private static final Logger LOG = Logger.getLogger(LobbyService.class.getName());
    private static final int CHAT_HISTORY = 50;
    private static final int CHAT_MAX_LEN = 500;

    private final SessionManager sessions;
    private final UserRepository users;
    private final long awayMs;
    private final Map<Long, PlayerStatus> status = new HashMap<>();
    private final Map<Long, Long> lastActivity = new HashMap<>();
    private final Deque<ChatLine> chat = new ArrayDeque<>();
    private MatchmakingService match;

    public LobbyService(ServerConfig config, ServerEventLoop loop, SessionManager sessions, UserRepository users) {
        this.sessions = sessions;
        this.users = users;
        this.awayMs = TimeUnit.SECONDS.toMillis(config.awaySec());
        long checkSec = Math.max(1, Math.min(30, config.awaySec() / 2));
        loop.scheduleAtFixedRate(this::checkAway, checkSec, checkSec, TimeUnit.SECONDS);
    }

    public void setMatchmaking(MatchmakingService match) {
        this.match = match;
    }

    public void onLogin(long userId) {
        lastActivity.put(userId, System.currentTimeMillis());
        setStatus(userId, PlayerStatus.IDLE);
    }

    public void onLogout(long userId) {
        lastActivity.remove(userId);
        setStatus(userId, PlayerStatus.OFFLINE);
    }

    public PlayerStatus statusOf(long userId) {
        return status.getOrDefault(userId, PlayerStatus.OFFLINE);
    }

    /** Changes a player's status and tells everyone online. */
    public void setStatus(long userId, PlayerStatus newStatus) {
        PlayerStatus old = newStatus == PlayerStatus.OFFLINE ? status.remove(userId) : status.put(userId, newStatus);
        if (old != newStatus) publish(userId);
    }

    /** Re-broadcasts a player after their stats (elo, record) changed. */
    public void publish(long userId) {
        try {
            users.findById(userId).ifPresent(u -> broadcast(Message.of(MsgType.LOBBY_PLAYER,
                    new PlayerUpdate(u.toInfo(statusOf(userId))))));
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "Could not load user " + userId, e);
        }
    }

    public UserInfo info(UserRecord u) {
        return u.toInfo(statusOf(u.id()));
    }

    /** Any user action counts as activity; brings an AWAY player back to IDLE. */
    public void touch(long userId) {
        lastActivity.put(userId, System.currentTimeMillis());
        if (statusOf(userId) == PlayerStatus.AWAY) setStatus(userId, PlayerStatus.IDLE);
    }

    private void checkAway() {
        long now = System.currentTimeMillis();
        for (Map.Entry<Long, Long> e : List.copyOf(lastActivity.entrySet())) {
            if (statusOf(e.getKey()) == PlayerStatus.IDLE && now - e.getValue() > awayMs) {
                setStatus(e.getKey(), PlayerStatus.AWAY);
            }
        }
    }

    // ---- handlers ----

    public void onGet(ClientConnection conn, Message msg) throws SQLException {
        List<UserInfo> players = new ArrayList<>();
        for (UserRecord u : users.findAll()) players.add(info(u));
        players.sort(Comparator.comparing((UserInfo u) -> !u.status().isOnline())
                .thenComparing(u -> u.username().toLowerCase()));
        MatchmakingService.View v = match.viewFor(conn.userId());
        conn.send(Message.reply(msg, MsgType.LOBBY_SNAPSHOT, new Snapshot(players, List.copyOf(chat),
                v.openGames(), v.challengesToMe(), v.myGame(), v.invitationsToMyGame(), v.myInvitedGameIds())));
    }

    public void onChat(ClientConnection conn, Message msg) throws SQLException {
        String text = msg.payloadAs(ChatSend.class).text();
        text = text == null ? "" : text.strip();
        if (text.isEmpty()) return;
        if (text.length() > CHAT_MAX_LEN) {
            throw new ServiceException(ErrorCode.BAD_REQUEST, "Mesaj en fazla " + CHAT_MAX_LEN + " karakter olabilir.");
        }
        String from = users.findById(conn.userId()).map(UserRecord::username).orElse("?");
        ChatLine line = new ChatLine(from, text, System.currentTimeMillis());
        chat.addLast(line);
        while (chat.size() > CHAT_HISTORY) chat.removeFirst();
        broadcast(Message.of(MsgType.LOBBY_CHAT, line));
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    public void onActivity(ClientConnection conn, Message msg) {
        // touch() already ran in dispatch
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    public void broadcast(Message m) {
        for (ClientConnection c : sessions.all()) c.send(m);
    }
}
