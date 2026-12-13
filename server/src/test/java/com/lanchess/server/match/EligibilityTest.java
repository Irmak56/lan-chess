package com.lanchess.server.match;

import com.lanchess.server.db.UserRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EligibilityTest {
    private static UserRecord player(int elo, int decisiveGames) {
        return new UserRecord(1, "u", "", "", elo, decisiveGames, decisiveGames, 0, 0, 0, 0);
    }

    @Test
    void unrankedMayPlayAnyone() {
        assertTrue(Eligibility.canPlay(player(1200, 2), player(2500, 50), 200));
        assertTrue(Eligibility.canPlay(player(2500, 50), player(1200, 4), 200));
    }

    @Test
    void rankedPlayersMustBeWithinRange() {
        assertTrue(Eligibility.canPlay(player(1500, 5), player(1700, 9), 200));
        assertFalse(Eligibility.canPlay(player(1500, 5), player(1701, 9), 200));
    }
}
