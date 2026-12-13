package com.lanchess.server;

import com.lanchess.common.model.ColorChoice;
import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.PieceColor;
import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.model.Termination;
import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.LoginResponse;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.ErrorPayload;
import com.lanchess.common.protocol.GameLobbyMessages.CreateGame;
import com.lanchess.common.protocol.GameLobbyMessages.InviteDecision;
import com.lanchess.common.protocol.GameLobbyMessages.OpenGameAdded;
import com.lanchess.common.protocol.GameMessages.ConnectionNotice;
import com.lanchess.common.protocol.GameMessages.GameEnd;
import com.lanchess.common.protocol.GameMessages.GameRef;
import com.lanchess.common.protocol.GameMessages.GameStart;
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
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameFlowTest {
    /** host plays white */
    static final GameSettings CASUAL = new GameSettings(300, 0, false, ColorChoice.WHITE, true, true, true, true);
    static final GameSettings RATED = new GameSettings(300, 0, true, ColorChoice.RANDOM, true, true, true, true);

    @TempDir
    Path tmp;
    ChessServer server;
    int port;
    Path dbFile;
    final List<TestClient> clients = new ArrayList<>();

    @BeforeEach
    void startServer() throws Exception {
        dbFile = tmp.resolve("t.db");
        server = new ChessServer(ServerConfig.load().withPort(0).withDbPath(dbFile.toString()).withDisconnectGraceSec(1));
        port = server.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        clients.forEach(TestClient::close);
        server.close();
    }

    record Player(TestClient c, long id, String name) {}

    private Player login(String name, boolean register) throws Exception {
        TestClient c = new TestClient(port);
        clients.add(c);
        if (register) c.request(MsgType.AUTH_REGISTER, new RegisterRequest(name, "sifre1234"));
        Message m = c.request(MsgType.AUTH_LOGIN, new LoginRequest(name, "sifre1234"));
        return new Player(c, m.payloadAs(LoginResponse.class).user().id(), name);
    }

    private static Message ok(Message m) {
        assertTrue(!MsgType.ERROR.equals(m.type()), () -> "unexpected error " + m.payloadAs(ErrorPayload.class));
        return m;
    }

    /** Returns {white, black, gameId}. */
    private Object[] startGame(Player host, Player guest, GameSettings s) throws Exception {
        long og = ok(host.c().request(MsgType.GAME_OPEN, new CreateGame(s))).payloadAs(OpenGameAdded.class).game().id();
        ok(guest.c().request(MsgType.INVITE_SEND, new com.lanchess.common.protocol.GameLobbyMessages.GameRef(og)));
        ok(host.c().request(MsgType.INVITE_ACCEPT, new InviteDecision(og, guest.id())));
        GameStart gs = host.c().await(MsgType.GAME_START).payloadAs(GameStart.class);
        guest.c().await(MsgType.GAME_START);
        boolean hostWhite = gs.white().id() == host.id();
        return new Object[]{hostWhite ? host : guest, hostWhite ? guest : host, gs.gameId()};
    }

    private static void move(Player p, long gameId, String uci) throws Exception {
        ok(p.c().request(MsgType.GAME_MOVE, new MoveRequest(gameId, uci)));
    }

    @Test
    void ratedGamePlayedToMateIsStored() throws Exception {
        Player a = login("Ali", true), b = login("Berk", true);
        Object[] g = startGame(a, b, RATED);
        Player w = (Player) g[0], bl = (Player) g[1];
        long id = (long) g[2];

        // illegal move is refused, nothing broadcast
        assertEquals(MsgType.ERROR, w.c().request(MsgType.GAME_MOVE, new MoveRequest(id, "e2e5")).type());
        move(w, id, "f2f3");
        MovePlayed mp = bl.c().await(MsgType.GAME_MOVED).payloadAs(MovePlayed.class);
        assertEquals("f3", mp.san());
        move(bl, id, "e7e5");
        move(w, id, "g2g4");
        move(bl, id, "d8h4");

        GameEnd end = w.c().await(MsgType.GAME_END).payloadAs(GameEnd.class);
        assertEquals(Termination.CHECKMATE, end.termination());
        assertEquals(PieceColor.BLACK, end.winner());
        // both are still in placement, so their ratings are not revealed
        assertEquals(0, end.elo().whiteAfter());
        bl.c().await(MsgType.GAME_END);

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
             ResultSet rs = c.createStatement().executeQuery(
                     "SELECT g.result, g.termination, g.pgn, g.white_elo_after, g.black_elo_after, "
                             + "(SELECT COUNT(*) FROM moves WHERE game_id = g.id) AS n FROM games g WHERE g.id = " + id)) {
            rs.next();
            assertEquals("0-1", rs.getString("result"));
            assertEquals("CHECKMATE", rs.getString("termination"));
            assertTrue(rs.getString("pgn").contains("1. f3 e5 2. g4 Qh4# 0-1"));
            assertEquals(1180, rs.getInt("white_elo_after"));
            assertEquals(1220, rs.getInt("black_elo_after"));
            assertEquals(4, rs.getInt("n"));
        }
        // both back to idle and free to play again
        assertEquals(MsgType.GAME_OPENED, w.c().request(MsgType.GAME_OPEN, new CreateGame(CASUAL)).type());
    }

    @Test
    void drawOfferAndTakeback() throws Exception {
        Player a = login("Ali", true), b = login("Berk", true);
        Object[] g = startGame(a, b, CASUAL);
        Player w = (Player) g[0], bl = (Player) g[1];
        long id = (long) g[2];

        move(w, id, "e2e4");
        move(bl, id, "e7e5");
        ok(w.c().request(MsgType.GAME_OFFER, new Offer(id, OfferKind.TAKEBACK)));
        assertEquals(OfferKind.TAKEBACK, bl.c().await(MsgType.GAME_OFFER_NOTICE).payloadAs(OfferNotice.class).kind());
        ok(bl.c().request(MsgType.GAME_OFFER_ANSWER, new OfferAnswer(id, OfferKind.TAKEBACK, true)));
        // skip the two normal move pushes, then the undo
        MovePlayed undo;
        do {
            undo = w.c().await(MsgType.GAME_MOVED).payloadAs(MovePlayed.class);
        } while (!undo.undone());
        assertEquals(0, undo.ply());
        assertEquals(List.of(), undo.sanMoves());

        move(w, id, "d2d4");
        ok(bl.c().request(MsgType.GAME_OFFER, new Offer(id, OfferKind.DRAW)));
        w.c().await(MsgType.GAME_OFFER_NOTICE);
        ok(w.c().request(MsgType.GAME_OFFER_ANSWER, new OfferAnswer(id, OfferKind.DRAW, true)));
        GameEnd end = bl.c().await(MsgType.GAME_END).payloadAs(GameEnd.class);
        assertEquals(Termination.AGREEMENT, end.termination());
        assertNull(end.winner());
        assertNull(end.elo()); // casual
    }

    @Test
    void reconnectWithinGraceResumes() throws Exception {
        Player a = login("Ali", true), b = login("Berk", true);
        Object[] g = startGame(a, b, CASUAL);
        Player w = (Player) g[0], bl = (Player) g[1];
        long id = (long) g[2];
        move(w, id, "e2e4");

        bl.c().close();
        ConnectionNotice gone = w.c().await(MsgType.GAME_CONNECTION).payloadAs(ConnectionNotice.class);
        assertEquals(false, gone.connected());

        Player back = login(bl.name(), false);
        GameStart resumed = back.c().await(MsgType.GAME_START).payloadAs(GameStart.class);
        assertTrue(resumed.resumed());
        assertEquals(List.of("e4"), resumed.sanMoves());
        assertTrue(w.c().await(MsgType.GAME_CONNECTION).payloadAs(ConnectionNotice.class).connected());

        Thread.sleep(1500); // longer than the grace period: must not be abandoned
        move(back, id, "e7e5");
        assertEquals("e4", w.c().await(MsgType.GAME_MOVED).payloadAs(MovePlayed.class).san()); // own move echo
        assertEquals("e5", w.c().await(MsgType.GAME_MOVED).payloadAs(MovePlayed.class).san());
    }

    @Test
    void leavingForLongerThanGraceLoses() throws Exception {
        Player a = login("Ali", true), b = login("Berk", true);
        Object[] g = startGame(a, b, CASUAL);
        Player w = (Player) g[0], bl = (Player) g[1];

        bl.c().close();
        GameEnd end = w.c().await(MsgType.GAME_END).payloadAs(GameEnd.class);
        assertEquals(Termination.ABANDONED, end.termination());
        assertEquals(PieceColor.WHITE, end.winner());

        Player back = login(bl.name(), false);
        assertNotEquals(PlayerStatus.IN_GAME, back.c().request(MsgType.LOBBY_GET, null)
                .payloadAs(com.lanchess.common.protocol.LobbyMessages.Snapshot.class).players().stream()
                .filter(p -> p.id() == back.id()).findFirst().orElseThrow().status());
    }

    @Test
    void resignation() throws Exception {
        Player a = login("Ali", true), b = login("Berk", true);
        Object[] g = startGame(a, b, CASUAL);
        Player w = (Player) g[0], bl = (Player) g[1];
        ok(bl.c().request(MsgType.GAME_RESIGN, new GameRef((long) g[2])));
        GameEnd end = w.c().await(MsgType.GAME_END).payloadAs(GameEnd.class);
        assertEquals(Termination.RESIGNATION, end.termination());
        assertEquals(PieceColor.WHITE, end.winner());
    }
}
