package com.lanchess.server;

import com.lanchess.common.model.UserInfo;
import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.LoginResponse;
import com.lanchess.common.protocol.AuthMessages.RecoverRequest;
import com.lanchess.common.protocol.AuthMessages.RecoverResponse;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.AuthMessages.RegisterResponse;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.ErrorPayload;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AuthFlowTest {
    @TempDir
    Path tmp;
    ChessServer server;
    int port;

    @BeforeEach
    void startServer() throws Exception {
        ServerConfig cfg = ServerConfig.load().withPort(0).withDbPath(tmp.resolve("test.db").toString());
        server = new ChessServer(cfg);
        port = server.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
    }

    private static String errorCode(Message m) {
        assertEquals(MsgType.ERROR, m.type(), "expected an error, got " + m);
        return m.payloadAs(ErrorPayload.class).code();
    }

    @Test
    void registerLoginAndSingleSession() throws Exception {
        try (TestClient a = new TestClient(port); TestClient b = new TestClient(port)) {
            Message reg = a.request(MsgType.AUTH_REGISTER, new RegisterRequest("Ali", "sifre1234"));
            assertEquals(MsgType.AUTH_REGISTERED, reg.type());
            assertEquals(14, reg.payloadAs(RegisterResponse.class).recoveryCode().length());

            // case-insensitive uniqueness
            assertEquals(ErrorCode.USERNAME_TAKEN,
                    errorCode(b.request(MsgType.AUTH_REGISTER, new RegisterRequest("ali", "baskasifre"))));

            // lobby features need login
            assertEquals(ErrorCode.NOT_LOGGED_IN, errorCode(a.request(MsgType.AUTH_LOGOUT, null)));

            assertEquals(ErrorCode.BAD_CREDENTIALS,
                    errorCode(a.request(MsgType.AUTH_LOGIN, new LoginRequest("Ali", "yanlis1234"))));

            Message login = a.request(MsgType.AUTH_LOGIN, new LoginRequest("ALI", "sifre1234"));
            assertEquals(MsgType.AUTH_LOGGED_IN, login.type());
            UserInfo me = login.payloadAs(LoginResponse.class).user();
            assertEquals("Ali", me.username());
            assertFalse(me.ranked());
            assertNull(me.elo());

            // second session for the same account is refused
            assertEquals(ErrorCode.SESSION_ACTIVE,
                    errorCode(b.request(MsgType.AUTH_LOGIN, new LoginRequest("Ali", "sifre1234"))));
        }
    }

    @Test
    void sessionFreedWhenClientDisconnects() throws Exception {
        try (TestClient a = new TestClient(port)) {
            a.request(MsgType.AUTH_REGISTER, new RegisterRequest("Veli", "sifre1234"));
            assertEquals(MsgType.AUTH_LOGGED_IN,
                    a.request(MsgType.AUTH_LOGIN, new LoginRequest("Veli", "sifre1234")).type());
        }
        Thread.sleep(300);
        try (TestClient b = new TestClient(port)) {
            assertEquals(MsgType.AUTH_LOGGED_IN,
                    b.request(MsgType.AUTH_LOGIN, new LoginRequest("Veli", "sifre1234")).type());
        }
    }

    @Test
    void recoveryCodeResetsPasswordAndRotates() throws Exception {
        try (TestClient a = new TestClient(port)) {
            String code = a.request(MsgType.AUTH_REGISTER, new RegisterRequest("Ayse", "eskisifre1"))
                    .payloadAs(RegisterResponse.class).recoveryCode();

            assertEquals(ErrorCode.BAD_RECOVERY, errorCode(a.request(MsgType.AUTH_RECOVER,
                    new RecoverRequest("Ayse", "AAAA-BBBB-CCCC", "yenisifre1"))));

            Message rec = a.request(MsgType.AUTH_RECOVER,
                    new RecoverRequest("ayse", code.toLowerCase().replace("-", " "), "yenisifre1"));
            assertEquals(MsgType.AUTH_RECOVERED, rec.type());
            String newCode = rec.payloadAs(RecoverResponse.class).newRecoveryCode();
            assertNotEquals(code, newCode);

            // old code no longer works
            assertEquals(ErrorCode.BAD_RECOVERY, errorCode(a.request(MsgType.AUTH_RECOVER,
                    new RecoverRequest("Ayse", code, "baskasifre1"))));

            assertEquals(ErrorCode.BAD_CREDENTIALS,
                    errorCode(a.request(MsgType.AUTH_LOGIN, new LoginRequest("Ayse", "eskisifre1"))));
            assertEquals(MsgType.AUTH_LOGGED_IN,
                    a.request(MsgType.AUTH_LOGIN, new LoginRequest("Ayse", "yenisifre1")).type());
        }
    }

    @Test
    void validatesInput() throws Exception {
        try (TestClient a = new TestClient(port)) {
            assertEquals(ErrorCode.INVALID_USERNAME,
                    errorCode(a.request(MsgType.AUTH_REGISTER, new RegisterRequest("a b", "sifre1234"))));
            assertEquals(ErrorCode.INVALID_PASSWORD,
                    errorCode(a.request(MsgType.AUTH_REGISTER, new RegisterRequest("Mehmet", "kisa"))));
            assertEquals(ErrorCode.BAD_REQUEST, errorCode(a.request("NOPE", null)));
        }
    }
}
