package com.lanchess.server;

import com.lanchess.common.model.ColorChoice;
import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.Termination;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.LoginResponse;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.ErrorPayload;
import com.lanchess.common.protocol.GameLobbyMessages.CreateGame;
import com.lanchess.common.protocol.GameLobbyMessages.InviteDecision;
import com.lanchess.common.protocol.GameLobbyMessages.OpenGameAdded;
import com.lanchess.common.protocol.GameMessages.GameRef;
import com.lanchess.common.protocol.GameMessages.GameStart;
import com.lanchess.common.protocol.GameMessages.MoveRequest;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.common.protocol.ProfileMessages.Leaderboard;
import com.lanchess.common.protocol.ProfileMessages.Profile;
import com.lanchess.common.protocol.ProfileMessages.Replay;
import com.lanchess.common.protocol.ProfileMessages.UserRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileFlowTest {
    static final GameSettings RATED_WHITE_HOST = new GameSettings(300, 0, true, ColorChoice.RANDOM, false, true, true, true);

    @TempDir
    Path tmp;
    ChessServer server;
    int port;
    final List<TestClient> clients = new ArrayList<>();

    @BeforeEach
    void startServer() throws Exception {
        server = new ChessServer(ServerConfig.load().withPort(0).withDbPath(tmp.resolve("t.db").toString()));
        port = server.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        clients.forEach(TestClient::close);
        server.close();
    }

    record Player(TestClient c, long id) {}

    private Player login(String name) throws Exception {
        TestClient c = new TestClient(port);
        clients.add(c);
        c.request(MsgType.AUTH_REGISTER, new RegisterRequest(name, "sifre1234"));
        Message m = c.request(MsgType.AUTH_LOGIN, new LoginRequest(name, "sifre1234"));
        return new Player(c, m.payloadAs(LoginResponse.class).user().id());
    }

    private static Message ok(Message m) {
        assertTrue(!MsgType.ERROR.equals(m.type()), () -> "unexpected error " + m.payloadAs(ErrorPayload.class));
        return m;
    }

    /** Plays a game in which `loser` resigns after one move each (or immediately); returns the game id. */
    private long playAndResign(Player host, Player guest, Player loser, boolean withMoves) throws Exception {
        long og = ok(host.c().request(MsgType.GAME_OPEN, new CreateGame(RATED_WHITE_HOST))).payloadAs(OpenGameAdded.class).game().id();
        ok(guest.c().request(MsgType.INVITE_SEND, new com.lanchess.common.protocol.GameLobbyMessages.GameRef(og)));
        ok(host.c().request(MsgType.INVITE_ACCEPT, new InviteDecision(og, guest.id())));
        GameStart gs = host.c().await(MsgType.GAME_START).payloadAs(GameStart.class);
        guest.c().await(MsgType.GAME_START);
        if (withMoves) {
            Player white = gs.white().id() == host.id() ? host : guest;
            Player black = white == host ? guest : host;
            ok(white.c().request(MsgType.GAME_MOVE, new MoveRequest(gs.gameId(), "e2e4")));
            ok(black.c().request(MsgType.GAME_MOVE, new MoveRequest(gs.gameId(), "e7e5")));
        }
        ok(loser.c().request(MsgType.GAME_RESIGN, new GameRef(gs.gameId())));
        host.c().await(MsgType.GAME_END);
        guest.c().await(MsgType.GAME_END);
        return gs.gameId();
    }

    @Test
    void historyReplayAndPlacement() throws Exception {
        Player a = login("Ali"), b = login("Berk");
        long first = playAndResign(a, b, b, true);

        Profile p = ok(a.c().request(MsgType.PROFILE_GET, new UserRef(a.id()))).payloadAs(Profile.class);
        assertFalse(p.user().ranked());
        assertEquals(1, p.games().size());
        assertNull(p.games().get(0).eloDelta()); // placement: hidden
        assertTrue(p.eloHistory().isEmpty());

        Replay r = ok(a.c().request(MsgType.REPLAY_GET, new com.lanchess.common.protocol.ProfileMessages.GameRef(first)))
                .payloadAs(Replay.class);
        assertEquals(List.of("e4", "e5"), r.moves().stream().map(m -> m.san()).toList());
        assertEquals(Termination.RESIGNATION, r.termination());
        assertTrue(r.pgn().contains("1. e4 e5"));

        assertEquals(0, ok(a.c().request(MsgType.LEADERBOARD_GET, null)).payloadAs(Leaderboard.class).players().size());

        // four more decisive rated games -> both players become ranked after the fifth
        for (int i = 0; i < 4; i++) playAndResign(a, b, i % 2 == 0 ? b : a, false);

        List<UserInfo> board = ok(a.c().request(MsgType.LEADERBOARD_GET, null)).payloadAs(Leaderboard.class).players();
        assertEquals(2, board.size());
        assertEquals("Ali", board.get(0).username()); // won 3 of 5
        assertNotNull(board.get(0).elo());
        assertNotNull(board.get(0).title());

        Profile ranked = ok(b.c().request(MsgType.PROFILE_GET, new UserRef(a.id()))).payloadAs(Profile.class);
        assertTrue(ranked.user().ranked());
        assertEquals(5, ranked.eloHistory().size());
        assertNotNull(ranked.games().get(0).eloDelta());
        assertEquals(3, ranked.user().wins());
    }
}
