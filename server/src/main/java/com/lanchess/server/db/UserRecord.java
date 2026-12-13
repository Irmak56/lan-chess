package com.lanchess.server.db;

import com.lanchess.common.model.PlayerStatus;
import com.lanchess.common.model.RankTitles;
import com.lanchess.common.model.UserInfo;

public record UserRecord(
        long id,
        String username,
        String passwordHash,
        String recoveryHash,
        int elo,
        int decisiveRatedCount,
        int ratedCount,
        int wins,
        int losses,
        int draws,
        long createdAt) {

    /** Rating becomes visible after this many decisive rated games. */
    public static final int PLACEMENT_GAMES = 5;

    public boolean ranked() {
        return decisiveRatedCount >= PLACEMENT_GAMES;
    }

    public UserInfo toInfo(PlayerStatus status) {
        boolean ranked = ranked();
        return new UserInfo(id, username, ranked,
                ranked ? elo : null,
                ranked ? RankTitles.titleFor(elo) : null,
                wins, losses, draws, ratedCount, status);
    }
}
