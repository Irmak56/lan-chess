package com.lanchess.server;

import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.LobbyMessages.ChatLine;
import com.lanchess.common.protocol.LobbyMessages.ChatSend;
import com.lanchess.common.protocol.LobbyMessages.PlayerUpdate;
import com.lanchess.common.protocol.LobbyMessages.Snapshot;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LobbyFlowTest {
    @TempDir
    Path tmp;
    ChessServer server;
    int port;

    @BeforeEach
    void startServer() throws Exception {
        ServerConfig cfg = ServerConfig.load().withPort(0).withDbPath(tmp.resolve("t.db").toString()).withAwaySec(2);
        server = new ChessServer(cfg);
        port = server.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
    }

    private TestClient login(String name) throws Exception {
        TestClient c = new TestClient(port);
        c.request(MsgType.AUTH_REGISTER, new RegisterRequest(name, "sifre1234"));
        assertEquals(MsgType.AUTH_LOGGED_IN, c.request(MsgType.AUTH_LOGIN, new LoginRequest(name, "sifre1234")).type());
        return c;
    }

    /** Next LOBBY_PLAYER push about the given player. */
    private static UserInfo nextUpdateFor(TestClient c, String name) throws Exception {
        while (true) {
            UserInfo u = c.await(MsgType.LOBBY_PLAYER).payloadAs(PlayerUpdate.class).player();
            if (u.username().equals(name)) return u;
        }
    }

    @Test
    void presenceChatAndAway() throws Exception {
        // an offline registered user must still be listed
        try (TestClient z = new TestClient(port)) {
            z.request(MsgType.AUTH_REGISTER, new RegisterRequest("Zeynep", "sifre1234"));
        }
        try (TestClient a = login("Ali")) {
            TestClient b = login("Berk");
            assertEquals(PlayerStatus.IDLE, nextUpdateFor(a, "Berk").status());

            Snapshot snap = a.request(MsgType.LOBBY_GET, null).payloadAs(Snapshot.class);
            assertEquals(3, snap.players().size());
            assertEquals(PlayerStatus.OFFLINE, snap.players().get(2).status()); // online first
            assertEquals("Zeynep", snap.players().get(2).username());

            b.request(MsgType.LOBBY_CHAT_SEND, new ChatSend("selam"));
            ChatLine line = a.await(MsgType.LOBBY_CHAT).payloadAs(ChatLine.class);
            assertEquals("Berk", line.from());
            assertEquals("selam", line.text());

            // Berk stays silent -> AWAY; activity brings him back
            assertEquals(PlayerStatus.AWAY, nextUpdateFor(a, "Berk").status());
            b.request(MsgType.LOBBY_ACTIVITY, null);
            assertEquals(PlayerStatus.IDLE, nextUpdateFor(a, "Berk").status());

            b.close();
            assertEquals(PlayerStatus.OFFLINE, nextUpdateFor(a, "Berk").status());
        }
    }
}
