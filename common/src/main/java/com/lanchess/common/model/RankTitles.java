package com.lanchess.common.model;

/** Chess-style title for a visible rating. */
public final class RankTitles {
    private RankTitles() {}

    private static final int[] FLOORS = {2400, 2300, 2200, 2000, 1800, 1600, 1400, 1200, 1000};
    private static final String[] NAMES = {
            "Grandmaster", "International Master", "FIDE Master", "Candidate Master",
            "Expert", "Class A", "Class B", "Class C", "Class D"};

    public static String titleFor(int elo) {
        for (int i = 0; i < FLOORS.length; i++) {
            if (elo >= FLOORS[i]) return NAMES[i];
        }
        return "Acemi";
    }
}
