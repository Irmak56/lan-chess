package com.lanchess.client.net;

import com.lanchess.common.protocol.ErrorPayload;

/** The server refused a request; getMessage() is the user-facing text. */
public final class ServerError extends RuntimeException {
    private final String code;

    public ServerError(ErrorPayload payload) {
        super(payload.message());
        this.code = payload.code();
    }

    public String code() {
        return code;
    }
}
