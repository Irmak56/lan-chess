package com.lanchess.server.profile;

import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.common.protocol.ProfileMessages.GameRef;
import com.lanchess.common.protocol.ProfileMessages.Leaderboard;
import com.lanchess.common.protocol.ProfileMessages.Profile;
import com.lanchess.common.protocol.ProfileMessages.UserRef;
import com.lanchess.server.ServiceException;
import com.lanchess.server.db.HistoryRepository;
import com.lanchess.server.db.UserRecord;
import com.lanchess.server.db.UserRepository;
import com.lanchess.server.lobby.LobbyService;
import com.lanchess.server.net.ClientConnection;

import java.sql.SQLException;
import java.util.List;

/** Profiles, history, replays, leaderboard. Ratings of unranked players stay hidden everywhere. */
public final class ProfileService {
    private static final int HISTORY_LIMIT = 50;
    private static final int LEADERBOARD_LIMIT = 100;

    private final UserRepository users;
    private final HistoryRepository history;
    private final LobbyService lobby;

    public ProfileService(UserRepository users, HistoryRepository history, LobbyService lobby) {
        this.users = users;
        this.history = history;
        this.lobby = lobby;
    }

    public void onProfile(ClientConnection conn, Message msg) throws SQLException {
        long id = msg.payloadAs(UserRef.class).userId();
        UserRecord u = users.findById(id)
                .orElseThrow(() -> new ServiceException(ErrorCode.NOT_FOUND, "Böyle bir oyuncu yok."));
        boolean ranked = u.ranked();
        conn.send(Message.reply(msg, MsgType.PROFILE, new Profile(lobby.info(u), u.createdAt(),
                ranked ? history.eloHistory(id) : List.of(),
                history.recentGames(id, HISTORY_LIMIT, ranked))));
    }

    public void onReplay(ClientConnection conn, Message msg) throws SQLException {
        long gameId = msg.payloadAs(GameRef.class).gameId();
        conn.send(Message.reply(msg, MsgType.REPLAY, history.replay(gameId)
                .orElseThrow(() -> new ServiceException(ErrorCode.NOT_FOUND, "Bu oyun bulunamadı ya da henüz bitmedi."))));
    }

    public void onLeaderboard(ClientConnection conn, Message msg) throws SQLException {
        List<UserInfo> list = history.leaderboard(users, LEADERBOARD_LIMIT).stream().map(lobby::info).toList();
        conn.send(Message.reply(msg, MsgType.LEADERBOARD, new Leaderboard(list)));
    }
}
