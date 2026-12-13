package com.lanchess.common.protocol;

import com.lanchess.common.model.Invitation;
import com.lanchess.common.model.OpenGame;
import com.lanchess.common.model.UserInfo;

import java.util.List;

/** Payloads of the LOBBY_* messages. */
public final class LobbyMessages {
    private LobbyMessages() {}

    public record ChatLine(String from, String text, long at) {}

    /**
     * Reply to LOBBY_GET: every registered player (online first), recent chat, the public open games,
     * challenges addressed to me, the game I host (or null) with its invitations, and the games I invited to.
     */
    public record Snapshot(
            List<UserInfo> players,
            List<ChatLine> chat,
            List<OpenGame> openGames,
            List<OpenGame> challengesToMe,
            OpenGame myGame,
            List<Invitation> invitationsToMyGame,
            List<Long> myInvitedGameIds) {}

    /** Push: one player's status or stats changed. */
    public record PlayerUpdate(UserInfo player) {}

    public record ChatSend(String text) {}
}
