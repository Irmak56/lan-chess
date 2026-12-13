package com.lanchess.common.protocol;

import com.lanchess.common.model.UserInfo;

/** Payloads of the AUTH_* messages. */
public final class AuthMessages {
    private AuthMessages() {}

    public record RegisterRequest(String username, String password) {}

    /** The recovery code is shown to the user exactly once. */
    public record RegisterResponse(String username, String recoveryCode) {}

    public record LoginRequest(String username, String password) {}

    public record LoginResponse(UserInfo user) {}

    public record RecoverRequest(String username, String recoveryCode, String newPassword) {}

    public record RecoverResponse(String newRecoveryCode) {}
}
