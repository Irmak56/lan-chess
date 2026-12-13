package com.lanchess.common.model;

/** A player asking to join an open game. */
public record Invitation(long gameId, UserInfo from, long at) {}
