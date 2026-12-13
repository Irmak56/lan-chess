package com.lanchess.common.model;

public enum PlayerStatus {
    OFFLINE,
    IDLE,
    AWAY,
    WAITING,
    IN_GAME;

    public boolean isOnline() {
        return this != OFFLINE;
    }

    /** Players who may open a game or send invitations. */
    public boolean isFree() {
        return this == IDLE || this == AWAY;
    }
}
