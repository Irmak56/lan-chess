package com.lanchess.common.model;

/** Everything the host picks when opening a game. Fixed once the game is opened. */
public record GameSettings(
        int baseSec,
        int incSec,
        boolean rated,
        ColorChoice color,
        boolean allowTakeback,
        boolean allowDrawOffers,
        boolean allowSpectators,
        boolean allowChat) {

    public static final int MIN_BASE_SEC = 30;
    public static final int MAX_BASE_SEC = 3 * 60 * 60;
    public static final int MAX_INC_SEC = 180;

    /** Rated games ignore the host's colour wish. */
    public ColorChoice effectiveColor() {
        return rated ? ColorChoice.RANDOM : color;
    }

    /** e.g. "5+3". */
    public String timeLabel() {
        String base = baseSec % 60 == 0 ? String.valueOf(baseSec / 60) : String.format("%.1f", baseSec / 60.0);
        return base + "+" + incSec;
    }

    public String speed() {
        long estimate = baseSec + 40L * incSec;
        if (estimate < 180) return "Bullet";
        if (estimate < 480) return "Blitz";
        if (estimate < 1500) return "Rapid";
        return "Classical";
    }
}
