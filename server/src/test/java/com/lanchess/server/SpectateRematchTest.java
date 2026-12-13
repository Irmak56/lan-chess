package com.lanchess.server;

import com.lanchess.common.model.ColorChoice;
import com.lanchess.common.model.GameSettings;
import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.LoginResponse;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.ErrorPayload;
import com.lanchess.common.protocol.GameLobbyMessages.CreateGame;
import com.lanchess.common.protocol.GameLobbyMessages.InviteDecision;
import com.lanchess.common.protocol.GameLobbyMessages.OpenGameAdded;
import com.lanchess.common.protocol.GameMessages.ChatSend;
import com.lanchess.common.protocol.GameMessages.GameChat;
import com.lanchess.common.protocol.GameMessages.GameEnd;
import com.lanchess.common.protocol.GameMessages.GameRef;
import com.lanchess.common.protocol.GameMessages.GameStart;
import com.lanchess.common.protocol.GameMessages.LiveGames;
import com.lanchess.common.protocol.GameMessages.MovePlayed;
import com.lanchess.common.protocol.GameMessages.MoveRequest;
import com.lanchess.common.protocol.GameMessages.Offer;
import com.lanchess.common.protocol.GameMessages.OfferAnswer;
import com.lanchess.common.protocol.GameMessages.OfferKind;
import com.lanchess.common.protocol.GameMessages.OfferNotice;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpectateRematchTest {
    static final GameSettings WATCHABLE = new GameSettings(300, 0, false, ColorChoice.WHITE, false, true, true, true);
    static final GameSettings PRIVATE = new GameSettings(300, 0, false, ColorChoice.WHITE, false, true, false, true);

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

    /** host plays white; returns game id */
    private long play(Player host, Player guest, GameSettings s) throws Exception {
        long og = ok(host.c().request(MsgType.GAME_OPEN, new CreateGame(s))).payloadAs(OpenGameAdded.class).game().id();
        ok(guest.c().request(MsgType.INVITE_SEND, new com.lanchess.common.protocol.GameLobbyMessages.GameRef(og)));
        ok(host.c().request(MsgType.INVITE_ACCEPT, new InviteDecision(og, guest.id())));
        guest.c().await(MsgType.GAME_START);
        return host.c().await(MsgType.GAME_START).payloadAs(GameStart.class).gameId();
    }

    @Test
    void spectatorFollowsGameAndHasOwnChat() throws Exception {
        Player a = login("Ali"), b = login("Berk"), c = login("Cem");
        long id = play(a, b, WATCHABLE);

        LiveGames live = ok(c.c().request(MsgType.LIVE_GAMES_GET, null)).payloadAs(LiveGames.class);
        assertEquals(1, live.games().size());
        GameStart seen = ok(c.c().request(MsgType.SPECTATE_START, new GameRef(id))).payloadAs(GameStart.class);
        assertTrue(seen.spectator());

        ok(a.c().request(MsgType.GAME_MOVE, new MoveRequest(id, "e2e4")));
        assertEquals("e4", c.c().await(MsgType.GAME_MOVED).payloadAs(MovePlayed.class).san());

        ok(c.c().request(MsgType.GAME_CHAT_SEND, new ChatSend(id, "güzel açılış")));
        assertTrue(c.c().await(MsgType.GAME_CHAT).payloadAs(GameChat.class).spectatorChannel());
        ok(a.c().request(MsgType.GAME_CHAT_SEND, new ChatSend(id, "iyi oyunlar")));
        GameChat toB = b.c().await(MsgType.GAME_CHAT).payloadAs(GameChat.class);
        assertEquals("iyi oyunlar", toB.text()); // B never got the spectator line first
        // spectators do not see the players' chat
        Message m;
        while ((m = c.c().poll(300)) != null) assertNotEquals(MsgType.GAME_CHAT, m.type());

        ok(b.c().request(MsgType.GAME_RESIGN, new GameRef(id)));
        c.c().await(MsgType.GAME_END);
    }

    @Test
    void spectatorsCanBeDisallowed() throws Exception {
        Player a = login("Ali"), b = login("Berk"), c = login("Cem");
        long id = play(a, b, PRIVATE);
        assertEquals(0, ok(c.c().request(MsgType.LIVE_GAMES_GET, null)).payloadAs(LiveGames.class).games().size());
        Message r = c.c().request(MsgType.SPECTATE_START, new GameRef(id));
        assertEquals(ErrorCode.NOT_ALLOWED, r.payloadAs(ErrorPayload.class).code());
    }

    @Test
    void rematchSwapsColours() throws Exception {
        Player a = login("Ali"), b = login("Berk");
        long id = play(a, b, WATCHABLE);
        ok(b.c().request(MsgType.GAME_RESIGN, new GameRef(id)));
        a.c().await(MsgType.GAME_END);
        b.c().await(MsgType.GAME_END);

        ok(b.c().request(MsgType.GAME_OFFER, new Offer(id, OfferKind.REMATCH)));
        OfferNotice n = a.c().await(MsgType.GAME_OFFER_NOTICE).payloadAs(OfferNotice.class);
        assertEquals(OfferKind.REMATCH, n.kind());
        ok(a.c().request(MsgType.GAME_OFFER_ANSWER, new OfferAnswer(id, OfferKind.REMATCH, true)));

        GameStart again = a.c().await(MsgType.GAME_START).payloadAs(GameStart.class);
        assertNotEquals(id, again.gameId());
        assertEquals("Berk", again.white().username());
        assertTrue(b.c().await(MsgType.GAME_OFFER_NOTICE).payloadAs(OfferNotice.class).accepted());
        // the same finished game cannot be rematched twice
        Message twice = b.c().request(MsgType.GAME_OFFER, new Offer(id, OfferKind.REMATCH));
        assertEquals(MsgType.ERROR, twice.type());
    }
}
