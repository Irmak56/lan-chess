package com.lanchess.common.protocol;

/** Message type names. Requests from the client, replies/pushes from the server. */
public final class MsgType {
    private MsgType() {}

    // generic
    public static final String OK = "OK";
    public static final String ERROR = "ERROR";
    public static final String PING = "PING";
    public static final String PONG = "PONG";

    // auth
    public static final String AUTH_REGISTER = "AUTH_REGISTER";
    public static final String AUTH_REGISTERED = "AUTH_REGISTERED";
    public static final String AUTH_LOGIN = "AUTH_LOGIN";
    public static final String AUTH_LOGGED_IN = "AUTH_LOGGED_IN";
    public static final String AUTH_RECOVER = "AUTH_RECOVER";
    public static final String AUTH_RECOVERED = "AUTH_RECOVERED";
    public static final String AUTH_LOGOUT = "AUTH_LOGOUT";

    // lobby
    public static final String LOBBY_GET = "LOBBY_GET";
    public static final String LOBBY_SNAPSHOT = "LOBBY_SNAPSHOT";
    public static final String LOBBY_PLAYER = "LOBBY_PLAYER";
    public static final String LOBBY_CHAT_SEND = "LOBBY_CHAT_SEND";
    public static final String LOBBY_CHAT = "LOBBY_CHAT";
    /** Client saw keyboard/mouse input; keeps the player from going AWAY. */
    public static final String LOBBY_ACTIVITY = "LOBBY_ACTIVITY";

    // open games, invitations, challenges
    public static final String GAME_OPEN = "GAME_OPEN";
    public static final String GAME_OPENED = "GAME_OPENED";
    public static final String GAME_CANCEL = "GAME_CANCEL";
    public static final String OPEN_GAME_ADDED = "OPEN_GAME_ADDED";
    public static final String OPEN_GAME_REMOVED = "OPEN_GAME_REMOVED";
    public static final String INVITE_SEND = "INVITE_SEND";
    public static final String INVITE_WITHDRAW = "INVITE_WITHDRAW";
    public static final String INVITE_REJECT = "INVITE_REJECT";
    public static final String INVITE_ACCEPT = "INVITE_ACCEPT";
    public static final String INVITE_RECEIVED = "INVITE_RECEIVED";
    public static final String INVITE_WITHDRAWN = "INVITE_WITHDRAWN";
    public static final String INVITE_REMOVED = "INVITE_REMOVED";
    public static final String CHALLENGE_SEND = "CHALLENGE_SEND";
    public static final String CHALLENGE_ACCEPT = "CHALLENGE_ACCEPT";
    public static final String CHALLENGE_DECLINE = "CHALLENGE_DECLINE";

    // game
    public static final String GAME_START = "GAME_START";
    public static final String GAME_MOVE = "GAME_MOVE";
    public static final String GAME_MOVED = "GAME_MOVED";
    public static final String GAME_END = "GAME_END";
    public static final String GAME_RESIGN = "GAME_RESIGN";
    public static final String GAME_OFFER = "GAME_OFFER";
    public static final String GAME_OFFER_ANSWER = "GAME_OFFER_ANSWER";
    public static final String GAME_OFFER_NOTICE = "GAME_OFFER_NOTICE";
    public static final String GAME_CONNECTION = "GAME_CONNECTION";
    public static final String GAME_CHAT_SEND = "GAME_CHAT_SEND";
    public static final String GAME_CHAT = "GAME_CHAT";

    // spectating
    public static final String LIVE_GAMES_GET = "LIVE_GAMES_GET";
    public static final String LIVE_GAMES = "LIVE_GAMES";
    public static final String SPECTATE_START = "SPECTATE_START";
    public static final String SPECTATE_STOP = "SPECTATE_STOP";

    // profile & history
    public static final String PROFILE_GET = "PROFILE_GET";
    public static final String PROFILE = "PROFILE";
    public static final String REPLAY_GET = "REPLAY_GET";
    public static final String REPLAY = "REPLAY";
    public static final String LEADERBOARD_GET = "LEADERBOARD_GET";
    public static final String LEADERBOARD = "LEADERBOARD";
}
