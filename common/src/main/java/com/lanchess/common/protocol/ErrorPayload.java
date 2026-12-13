package com.lanchess.common.protocol;

/** code is machine-readable, message is shown to the user. */
public record ErrorPayload(String code, String message) {}
