package com.lanchess.common.model;

/** How a game ended. */
public enum Termination {
    CHECKMATE,
    RESIGNATION,
    TIMEOUT,
    /** flag fell, but the opponent had no mating material */
    TIMEOUT_INSUFFICIENT,
    STALEMATE,
    THREEFOLD_REPETITION,
    FIFTY_MOVE_RULE,
    INSUFFICIENT_MATERIAL,
    AGREEMENT,
    /** a player left and did not return within the grace period */
    ABANDONED;

    public String turkish() {
        return switch (this) {
            case CHECKMATE -> "Mat";
            case RESIGNATION -> "Pes etti";
            case TIMEOUT -> "Süre bitti";
            case TIMEOUT_INSUFFICIENT -> "Süre bitti, rakipte mat edecek materyal yok";
            case STALEMATE -> "Pat";
            case THREEFOLD_REPETITION -> "Üç kez tekrar";
            case FIFTY_MOVE_RULE -> "50 hamle kuralı";
            case INSUFFICIENT_MATERIAL -> "Yetersiz materyal";
            case AGREEMENT -> "Anlaşmalı beraberlik";
            case ABANDONED -> "Oyuncu bağlantısı kopup geri dönmedi";
        };
    }
}
