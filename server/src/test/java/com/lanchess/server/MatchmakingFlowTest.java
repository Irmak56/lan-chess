package com.lanchess.server;

import com.lanchess.common.model.ColorChoice;
import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.OpenGame;
import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.ErrorPayload;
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
import com.lanchess.common.protocol.GameMessages.GameStart;
import com.lanchess.common.protocol.AuthMessages.LoginResponse;
import com.lanchess.common.protocol.LobbyMessages.Snapshot;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchmakingFlowTest {
    static final GameSettings CASUAL_WHITE =
            new GameSettings(300, 3, false, ColorChoice.WHITE, true, true, true, true);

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
        assertTrue(!MsgType.ERROR.equals(m.type()), () -> "unexpected error " + m);
        return m;
    }

    private static String err(Message m) {
        assertEquals(MsgType.ERROR, m.type(), () -> "expected error, got " + m);
        return m.payloadAs(ErrorPayload.class).code();
    }

    private static long open(Player p, GameSettings s) throws Exception {
        return ok(p.c().request(MsgType.GAME_OPEN, new CreateGame(s))).payloadAs(OpenGameAdded.class).game().id();
    }

    @Test
    void acceptStartsGameAndClearsEveryOtherInvitation() throws Exception {
        Player a = login("Ali"), b = login("Berk"), c = login("Cem"), d = login("Deniz");

        long gA = open(a, CASUAL_WHITE);
        long gD = open(d, CASUAL_WHITE);
        // the host is busy and may not invite elsewhere
        assertEquals(ErrorCode.BUSY, err(a.c().request(MsgType.INVITE_SEND, new GameRef(gD))));

        ok(b.c().request(MsgType.INVITE_SEND, new GameRef(gA)));
        ok(c.c().request(MsgType.INVITE_SEND, new GameRef(gA)));
        ok(b.c().request(MsgType.INVITE_SEND, new GameRef(gD)));
        assertEquals(ErrorCode.NOT_ALLOWED, err(b.c().request(MsgType.INVITE_SEND, new GameRef(gA))));
        assertEquals("Berk", a.c().await(MsgType.INVITE_RECEIVED).payloadAs(InviteReceived.class).invitation().from().username());
        assertEquals("Berk", d.c().await(MsgType.INVITE_RECEIVED).payloadAs(InviteReceived.class).invitation().from().username());

        // host picks Berk
        ok(a.c().request(MsgType.INVITE_ACCEPT, new InviteDecision(gA, b.id())));

        GameStart start = a.c().await(MsgType.GAME_START).payloadAs(GameStart.class);
        assertEquals("Ali", start.white().username()); // casual game, host chose white
        assertEquals("Berk", start.black().username());
        assertEquals(start.gameId(), b.c().await(MsgType.GAME_START).payloadAs(GameStart.class).gameId());

        InviteRemoved forCem = c.c().await(MsgType.INVITE_REMOVED).payloadAs(InviteRemoved.class);
        assertEquals(RemovalReason.GAME_STARTED_WITH_OTHER, forCem.reason());
        assertEquals(gA, forCem.gameId());

        InviteWithdrawn forDeniz = d.c().await(MsgType.INVITE_WITHDRAWN).payloadAs(InviteWithdrawn.class);
        assertEquals(RemovalReason.PLAYER_BUSY, forDeniz.reason());
        assertEquals(b.id(), forDeniz.userId());

        Snapshot snap = d.c().request(MsgType.LOBBY_GET, null).payloadAs(Snapshot.class);
        assertEquals(List.of(gD), snap.openGames().stream().map(OpenGame::id).toList());
        assertEquals(0, snap.invitationsToMyGame().size());
        assertEquals(PlayerStatus.IN_GAME, snap.players().stream()
                .filter(p -> p.username().equals("Ali")).findFirst().orElseThrow().status());
        assertEquals(PlayerStatus.WAITING, snap.players().stream()
                .filter(p -> p.username().equals("Deniz")).findFirst().orElseThrow().status());
    }

    @Test
    void withdrawRejectCancelAndDisconnect() throws Exception {
        Player c = login("Cem"), d = login("Deniz");
        long gD = open(d, CASUAL_WHITE);

        ok(c.c().request(MsgType.INVITE_SEND, new GameRef(gD)));
        ok(c.c().request(MsgType.INVITE_WITHDRAW, new GameRef(gD)));
        assertEquals(RemovalReason.WITHDRAWN,
                d.c().await(MsgType.INVITE_WITHDRAWN).payloadAs(InviteWithdrawn.class).reason());
        // accepting a withdrawn invitation fails cleanly
        assertEquals(ErrorCode.NOT_FOUND, err(d.c().request(MsgType.INVITE_ACCEPT, new InviteDecision(gD, c.id()))));

        ok(c.c().request(MsgType.INVITE_SEND, new GameRef(gD)));
        ok(d.c().request(MsgType.INVITE_REJECT, new InviteDecision(gD, c.id())));
        assertEquals(RemovalReason.REJECTED, c.c().await(MsgType.INVITE_REMOVED).payloadAs(InviteRemoved.class).reason());

        ok(c.c().request(MsgType.INVITE_SEND, new GameRef(gD)));
        ok(d.c().request(MsgType.GAME_CANCEL, new GameRef(gD)));
        assertEquals(RemovalReason.HOST_CANCELLED, c.c().await(MsgType.INVITE_REMOVED).payloadAs(InviteRemoved.class).reason());
        assertEquals(RemovalReason.HOST_CANCELLED,
                c.c().await(MsgType.OPEN_GAME_REMOVED).payloadAs(OpenGameRemoved.class).reason());

        // host disconnects -> invitees are told
        long gD2 = open(d, CASUAL_WHITE);
        ok(c.c().request(MsgType.INVITE_SEND, new GameRef(gD2)));
        d.c().close();
        assertEquals(RemovalReason.DISCONNECTED, c.c().await(MsgType.INVITE_REMOVED).payloadAs(InviteRemoved.class).reason());
        assertEquals(0, c.c().request(MsgType.LOBBY_GET, null).payloadAs(Snapshot.class).openGames().size());
    }

    @Test
    void challengeIsPrivateAndCanBeDeclinedOrAccepted() throws Exception {
        Player c = login("Cem"), d = login("Deniz"), e = login("Ece");

        long g = ok(c.c().request(MsgType.CHALLENGE_SEND, new Challenge(d.id(), CASUAL_WHITE)))
                .payloadAs(OpenGameAdded.class).game().id();
        OpenGame received = d.c().await(MsgType.OPEN_GAME_ADDED).payloadAs(OpenGameAdded.class).game();
        assertEquals(d.id(), received.challengeTargetId());
        // not listed for others
        assertEquals(0, e.c().request(MsgType.LOBBY_GET, null).payloadAs(Snapshot.class).openGames().size());
        assertEquals(ErrorCode.NOT_FOUND, err(e.c().request(MsgType.INVITE_SEND, new GameRef(g))));

        ok(d.c().request(MsgType.CHALLENGE_DECLINE, new GameRef(g)));
        assertEquals(RemovalReason.DECLINED,
                c.c().await(MsgType.OPEN_GAME_REMOVED).payloadAs(OpenGameRemoved.class).reason());
        Snapshot snap = c.c().request(MsgType.LOBBY_GET, null).payloadAs(Snapshot.class);
        assertNull(snap.myGame());

        long g2 = ok(c.c().request(MsgType.CHALLENGE_SEND, new Challenge(d.id(), CASUAL_WHITE)))
                .payloadAs(OpenGameAdded.class).game().id();
        ok(d.c().request(MsgType.CHALLENGE_ACCEPT, new GameRef(g2)));
        assertEquals("Cem", d.c().await(MsgType.GAME_START).payloadAs(GameStart.class).white().username());
    }
}
