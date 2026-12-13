package com.lanchess.common.protocol;

public final class ErrorCode {
    private ErrorCode() {}

    public static final String BAD_REQUEST = "BAD_REQUEST";
    public static final String NOT_LOGGED_IN = "NOT_LOGGED_IN";
    public static final String ALREADY_LOGGED_IN = "ALREADY_LOGGED_IN";
    public static final String INVALID_USERNAME = "INVALID_USERNAME";
    public static final String INVALID_PASSWORD = "INVALID_PASSWORD";
    public static final String USERNAME_TAKEN = "USERNAME_TAKEN";
    public static final String BAD_CREDENTIALS = "BAD_CREDENTIALS";
    public static final String BAD_RECOVERY = "BAD_RECOVERY";
    public static final String SESSION_ACTIVE = "SESSION_ACTIVE";
    public static final String INTERNAL = "INTERNAL";
    public static final String BUSY = "BUSY";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String NOT_ALLOWED = "NOT_ALLOWED";
    public static final String NOT_ELIGIBLE = "NOT_ELIGIBLE";
    public static final String INVALID_SETTINGS = "INVALID_SETTINGS";
}
