package com.lanchess.server.game;

import com.lanchess.server.db.UserRecord;

/** Classic FIDE-style Elo. */
public final class EloService {
    private EloService() {}

    public static final int NEW_PLAYER_GAMES = 30;

    /** K=40 for the first 30 rated games, then 20, and 10 from 2400 up. */
    public static int kFactor(UserRecord u) {
        if (u.ratedCount() < NEW_PLAYER_GAMES) return 40;
        return u.elo() >= 2400 ? 10 : 20;
    }

    public static double expected(int rating, int opponent) {
        return 1.0 / (1.0 + Math.pow(10, (opponent - rating) / 400.0));
    }

    /** @param score 1 win, 0.5 draw, 0 loss */
    public static int newRating(int rating, int opponent, double score, int k) {
        return (int) Math.round(rating + k * (score - expected(rating, opponent)));
    }
}
