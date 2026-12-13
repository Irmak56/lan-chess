package com.lanchess.common.model;

/**
 * A game waiting for an opponent. challengeTargetId != null means a direct challenge that only
 * that player sees; otherwise it is listed in the lobby and anyone eligible may send an invitation.
 */
public record OpenGame(long id, UserInfo host, GameSettings settings, Long challengeTargetId, long createdAt) {

    public boolean isChallenge() {
        return challengeTargetId != null;
    }

    public OpenGame withHost(UserInfo newHost) {
        return new OpenGame(id, newHost, settings, challengeTargetId, createdAt);
    }
}
