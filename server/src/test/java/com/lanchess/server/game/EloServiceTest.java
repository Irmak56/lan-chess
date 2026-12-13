package com.lanchess.server.game;

import com.lanchess.server.db.UserRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EloServiceTest {
    private static UserRecord u(int elo, int rated) {
        return new UserRecord(1, "u", "", "", elo, rated, rated, 0, 0, 0, 0);
    }

    @Test
    void kFactorFollowsFideTiers() {
        assertEquals(40, EloService.kFactor(u(1200, 0)));
        assertEquals(40, EloService.kFactor(u(2500, 29)));
        assertEquals(20, EloService.kFactor(u(2399, 30)));
        assertEquals(10, EloService.kFactor(u(2400, 30)));
    }

    @Test
    void ratingUpdates() {
        assertEquals(1220, EloService.newRating(1200, 1200, 1, 40));
        assertEquals(1180, EloService.newRating(1200, 1200, 0, 40));
        assertEquals(1200, EloService.newRating(1200, 1200, 0.5, 40));
        // beating a much stronger player pays more
        assertEquals(1236, EloService.newRating(1200, 1600, 1, 40));
    }
}
