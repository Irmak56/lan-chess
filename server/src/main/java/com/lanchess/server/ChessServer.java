package com.lanchess.server;

import com.lanchess.common.protocol.AuthMessages.LoginRequest;
import com.lanchess.common.protocol.AuthMessages.LoginResponse;
import com.lanchess.common.protocol.AuthMessages.RecoverRequest;
import com.lanchess.common.protocol.AuthMessages.RecoverResponse;
import com.lanchess.common.protocol.AuthMessages.RegisterRequest;
import com.lanchess.common.protocol.AuthMessages.RegisterResponse;
import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.common.protocol.ErrorPayload;
import com.lanchess.common.protocol.JsonLineChannel;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.common.protocol.ProtocolException;
import com.lanchess.common.model.PlayerStatus;
import com.lanchess.server.auth.AuthService;
import com.lanchess.server.auth.SessionManager;
import com.lanchess.server.db.Database;
import com.lanchess.server.db.GameRepository;
import com.lanchess.server.db.HistoryRepository;
import com.lanchess.server.net.DiscoveryResponder;
import com.lanchess.server.profile.ProfileService;
import com.lanchess.server.db.UserRecord;
import com.lanchess.server.db.UserRepository;
import com.lanchess.server.lobby.LobbyService;
import com.lanchess.server.game.GameService;
import com.lanchess.server.match.MatchmakingService;
import com.lanchess.server.net.ClientConnection;
import com.lanchess.server.net.ServerEventLoop;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Wires the services together, accepts connections and dispatches messages on the event loop. */
public final class ChessServer implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(ChessServer.class.getName());

    @FunctionalInterface
    public interface Handler {
        void handle(ClientConnection conn, Message msg) throws Exception;
    }

    private record Route(Handler handler, boolean requiresLogin) {}

    private final ServerConfig config;
    private final ServerEventLoop loop = new ServerEventLoop();
    private final Database db;
    private final UserRepository users;
    private final AuthService auth;
    private final SessionManager sessions = new SessionManager();
    private final LobbyService lobby;
    private final GameService gamesSvc;
    private final MatchmakingService match;
    private final ProfileService profiles;
    private DiscoveryResponder discovery;
    private final Map<String, Route> routes = new HashMap<>();
    private final Set<ClientConnection> connections = new HashSet<>(); // event loop only

    private ServerSocket serverSocket;

    public ChessServer(ServerConfig config) throws SQLException {
        this.config = config;
        this.db = new Database(config.dbPath());
        this.users = new UserRepository(db);
        this.auth = new AuthService(users);
        this.lobby = new LobbyService(config, loop, sessions, users);
        this.gamesSvc = new GameService(config, loop, sessions, users, new GameRepository(db), lobby);
        this.match = new MatchmakingService(config, sessions, users, lobby, gamesSvc);
        lobby.setMatchmaking(match);
        this.profiles = new ProfileService(users, new HistoryRepository(db), lobby);
        gamesSvc.setRematchStarter(ids -> {
            for (long id : ids) match.clearFor(id);
        });
        registerRoutes();
    }

    private void registerRoutes() {
        route(MsgType.AUTH_REGISTER, false, this::onRegister);
        route(MsgType.AUTH_LOGIN, false, this::onLogin);
        route(MsgType.AUTH_RECOVER, false, this::onRecover);
        route(MsgType.AUTH_LOGOUT, true, this::onLogout);
        route(MsgType.LOBBY_GET, true, lobby::onGet);
        route(MsgType.LOBBY_CHAT_SEND, true, lobby::onChat);
        route(MsgType.LOBBY_ACTIVITY, true, lobby::onActivity);
        route(MsgType.GAME_OPEN, true, match::onOpen);
        route(MsgType.GAME_CANCEL, true, match::onCancel);
        route(MsgType.INVITE_SEND, true, match::onInvite);
        route(MsgType.INVITE_WITHDRAW, true, match::onWithdraw);
        route(MsgType.INVITE_REJECT, true, match::onReject);
        route(MsgType.INVITE_ACCEPT, true, match::onAccept);
        route(MsgType.CHALLENGE_SEND, true, match::onChallenge);
        route(MsgType.CHALLENGE_ACCEPT, true, match::onChallengeAccept);
        route(MsgType.CHALLENGE_DECLINE, true, match::onChallengeDecline);
        route(MsgType.GAME_MOVE, true, gamesSvc::onMove);
        route(MsgType.GAME_RESIGN, true, gamesSvc::onResign);
        route(MsgType.GAME_OFFER, true, gamesSvc::onOffer);
        route(MsgType.GAME_OFFER_ANSWER, true, gamesSvc::onOfferAnswer);
        route(MsgType.GAME_CHAT_SEND, true, gamesSvc::onChat);
        route(MsgType.LIVE_GAMES_GET, true, gamesSvc::onLiveGames);
        route(MsgType.SPECTATE_START, true, gamesSvc::onSpectateStart);
        route(MsgType.SPECTATE_STOP, true, gamesSvc::onSpectateStop);
        route(MsgType.PROFILE_GET, true, profiles::onProfile);
        route(MsgType.REPLAY_GET, true, profiles::onReplay);
        route(MsgType.LEADERBOARD_GET, true, profiles::onLeaderboard);
    }

    public void route(String type, boolean requiresLogin, Handler handler) {
        routes.put(type, new Route(handler, requiresLogin));
    }

    /** Binds the port and starts accepting. @return the bound port (useful when config port is 0). */
    public int start() throws IOException {
        serverSocket = new ServerSocket(config.port());
        int port = serverSocket.getLocalPort();
        Thread.ofPlatform().name("acceptor").daemon(false).start(this::acceptLoop);
        loop.scheduleAtFixedRate(this::heartbeat, config.pingIntervalSec(), config.pingIntervalSec(), TimeUnit.SECONDS);
        if (config.discoveryPort() > 0) {
            try {
                discovery = new DiscoveryResponder(config.discoveryPort(), port);
            } catch (IOException e) {
                LOG.warning("UDP discovery unavailable (" + e.getMessage() + "); clients must enter the IP manually.");
            }
        }
        LOG.info("Chess 2.0 server listening on port " + port);
        return port;
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket s = serverSocket.accept();
                ClientConnection conn = new ClientConnection(new JsonLineChannel(s));
                loop.submit(() -> connections.add(conn));
                conn.start((c, m) -> loop.submit(() -> dispatch(c, m)),
                        c -> loop.submit(() -> onDisconnect(c)));
                LOG.info("Client connected: " + conn.remoteAddress());
            } catch (IOException e) {
                if (!serverSocket.isClosed()) LOG.log(Level.WARNING, "Accept failed", e);
            }
        }
    }

    private void heartbeat() {
        long now = System.currentTimeMillis();
        long timeoutMs = TimeUnit.SECONDS.toMillis(config.pingTimeoutSec());
        for (ClientConnection c : Set.copyOf(connections)) {
            if (now - c.lastSeen() > timeoutMs) {
                LOG.info("Heartbeat timeout: " + c.remoteAddress());
                c.close(); // reader thread exits and triggers onDisconnect
            } else {
                c.send(new Message(MsgType.PING, null, null));
            }
        }
    }

    private void dispatch(ClientConnection conn, Message msg) {
        if (conn.isClosed()) return;
        Route route = routes.get(msg.type());
        try {
            if (route == null) {
                throw new ServiceException(ErrorCode.BAD_REQUEST, "Bilinmeyen istek: " + msg.type());
            }
            if (route.requiresLogin() && conn.userId() == null) {
                throw new ServiceException(ErrorCode.NOT_LOGGED_IN, "Önce giriş yapmalısın.");
            }
            if (conn.userId() != null) lobby.touch(conn.userId());
            route.handler().handle(conn, msg);
        } catch (ServiceException e) {
            conn.send(Message.reply(msg, MsgType.ERROR, new ErrorPayload(e.code(), e.getMessage())));
        } catch (ProtocolException e) {
            conn.send(Message.reply(msg, MsgType.ERROR, new ErrorPayload(ErrorCode.BAD_REQUEST, e.getMessage())));
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Handler failed for " + msg.type(), e);
            conn.send(Message.reply(msg, MsgType.ERROR,
                    new ErrorPayload(ErrorCode.INTERNAL, "Sunucu hatası, tekrar dene.")));
        }
    }

    private void onDisconnect(ClientConnection conn) {
        connections.remove(conn);
        sessions.unbind(conn).ifPresent(userId -> {
            LOG.info("User " + userId + " went offline");
            userLeft(userId);
        });
    }

    private void userLeft(long userId) {
        match.onUserLeft(userId);
        gamesSvc.onUserLeft(userId);
        lobby.onLogout(userId);
    }

    // ---- auth handlers ----

    private void onRegister(ClientConnection conn, Message msg) throws SQLException {
        RegisterRequest req = msg.payloadAs(RegisterRequest.class);
        AuthService.Registration reg = auth.register(req.username(), req.password());
        conn.send(Message.reply(msg, MsgType.AUTH_REGISTERED,
                new RegisterResponse(reg.user().username(), reg.recoveryCode())));
    }

    private void onLogin(ClientConnection conn, Message msg) throws SQLException {
        LoginRequest req = msg.payloadAs(LoginRequest.class);
        UserRecord user = auth.login(req.username(), req.password());
        sessions.bind(user.id(), conn);
        lobby.onLogin(user.id());
        PlayerStatus status = gamesSvc.isPlaying(user.id()) ? PlayerStatus.IN_GAME : PlayerStatus.IDLE;
        conn.send(Message.reply(msg, MsgType.AUTH_LOGGED_IN, new LoginResponse(user.toInfo(status))));
        // after the reply, so the client already shows the lobby when the board arrives
        gamesSvc.onUserReturned(user.id());
        LOG.info("User " + user.username() + " logged in from " + conn.remoteAddress());
    }

    private void onRecover(ClientConnection conn, Message msg) throws SQLException {
        RecoverRequest req = msg.payloadAs(RecoverRequest.class);
        String code = auth.recover(req.username(), req.recoveryCode(), req.newPassword());
        conn.send(Message.reply(msg, MsgType.AUTH_RECOVERED, new RecoverResponse(code)));
    }

    private void onLogout(ClientConnection conn, Message msg) {
        sessions.unbind(conn).ifPresent(this::userLeft);
        conn.send(Message.reply(msg, MsgType.OK, null));
    }

    // ---- accessors for later services and tests ----

    public ServerEventLoop loop() { return loop; }
    public SessionManager sessions() { return sessions; }
    public LobbyService lobby() { return lobby; }
    public GameService games() { return gamesSvc; }
    public UserRepository users() { return users; }
    public ServerConfig config() { return config; }

    @Override
    public void close() throws Exception {
        if (serverSocket != null) serverSocket.close();
        if (discovery != null) discovery.close();
        loop.submit(() -> connections.forEach(ClientConnection::close));
        loop.shutdown();
        db.close();
    }
}
