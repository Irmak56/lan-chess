package com.lanchess.common.protocol;

import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.Invitation;
import com.lanchess.common.model.OpenGame;

/** Payloads for opening games, invitations and challenges. */
public final class GameLobbyMessages {
    private GameLobbyMessages() {}

    /** Why an invitation or open game disappeared; the client words the notice from this. */
    public enum RemovalReason {
        /** host cancelled the open game */
        HOST_CANCELLED,
        /** host rejected this invitation */
        REJECTED,
        /** host started the game with another player */
        GAME_STARTED_WITH_OTHER,
        /** the inviting player withdrew */
        WITHDRAWN,
        /** the inviting player started another game or opened their own */
        PLAYER_BUSY,
        /** someone disconnected */
        DISCONNECTED,
        /** challenge declined by the target */
        DECLINED
    }

    public record CreateGame(GameSettings settings) {}

    public record GameRef(long gameId) {}

    /** Host acting on one invitation (accept / reject). */
    public record InviteDecision(long gameId, long userId) {}

    public record Challenge(long targetUserId, GameSettings settings) {}

    /** Push to everyone: a public game appeared / changed. Push to the target: a challenge arrived. */
    public record OpenGameAdded(OpenGame game) {}

    public record OpenGameRemoved(long gameId, RemovalReason reason) {}

    /** Push to the host. */
    public record InviteReceived(Invitation invitation) {}

    /** Push to the host: an invitation to their game is gone. */
    public record InviteWithdrawn(long gameId, long userId, String username, RemovalReason reason) {}

    /** Push to the inviting player: their invitation is gone. */
    public record InviteRemoved(long gameId, String hostName, RemovalReason reason) {}
}
