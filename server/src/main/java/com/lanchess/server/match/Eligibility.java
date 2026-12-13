package com.lanchess.server.match;

import com.lanchess.server.db.UserRecord;

/**
 * Who may play whom. Unranked players may join anyone, and anyone may join an unranked player;
 * two ranked players must be within the configured elo range.
 */
public final class Eligibility {
    private Eligibility() {}

    public static boolean canPlay(UserRecord a, UserRecord b, int eloRange) {
        if (!a.ranked() || !b.ranked()) return true;
        return Math.abs(a.elo() - b.elo()) <= eloRange;
    }
}
