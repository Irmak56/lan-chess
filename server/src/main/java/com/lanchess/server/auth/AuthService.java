package com.lanchess.server.auth;

import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.server.ServiceException;
import com.lanchess.server.db.UserRecord;
import com.lanchess.server.db.UserRepository;
import org.mindrot.jbcrypt.BCrypt;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Registration, login and password recovery. Session rules live in SessionManager. */
public final class AuthService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,20}");
    public static final int MIN_PASSWORD = 8;
    private static final int MAX_PASSWORD = 72; // bcrypt limit
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;

    public AuthService(UserRepository users) {
        this.users = users;
    }

    public record Registration(UserRecord user, String recoveryCode) {}

    public Registration register(String username, String password) throws SQLException {
        String name = username == null ? "" : username.trim();
        if (!USERNAME.matcher(name).matches()) {
            throw new ServiceException(ErrorCode.INVALID_USERNAME,
                    "Kullanıcı adı 3-20 karakter olmalı; sadece harf, rakam ve _ içerebilir.");
        }
        validatePassword(password);
        if (users.findByUsername(name).isPresent()) {
            throw taken();
        }
        String code = newRecoveryCode();
        try {
            long id = users.insert(name, hash(password), hash(normalizeCode(code)));
            return new Registration(users.findById(id).orElseThrow(), code);
        } catch (SQLException e) {
            if (e.getMessage() != null && e.getMessage().contains("UNIQUE")) throw taken();
            throw e;
        }
    }

    public UserRecord login(String username, String password) throws SQLException {
        Optional<UserRecord> user = username == null ? Optional.empty() : users.findByUsername(username.trim());
        if (user.isEmpty() || password == null || !BCrypt.checkpw(password, user.get().passwordHash())) {
            throw new ServiceException(ErrorCode.BAD_CREDENTIALS, "Kullanıcı adı veya şifre hatalı.");
        }
        return user.get();
    }

    /** @return the new recovery code (the old one stops working). */
    public String recover(String username, String recoveryCode, String newPassword) throws SQLException {
        Optional<UserRecord> user = username == null ? Optional.empty() : users.findByUsername(username.trim());
        if (user.isEmpty() || recoveryCode == null
                || !BCrypt.checkpw(normalizeCode(recoveryCode), user.get().recoveryHash())) {
            throw new ServiceException(ErrorCode.BAD_RECOVERY, "Kullanıcı adı veya kurtarma kodu hatalı.");
        }
        validatePassword(newPassword);
        String code = newRecoveryCode();
        users.updateCredentials(user.get().id(), hash(newPassword), hash(normalizeCode(code)));
        return code;
    }

    private static void validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD || password.length() > MAX_PASSWORD) {
            throw new ServiceException(ErrorCode.INVALID_PASSWORD,
                    "Şifre en az " + MIN_PASSWORD + ", en fazla " + MAX_PASSWORD + " karakter olmalı.");
        }
    }

    private static ServiceException taken() {
        return new ServiceException(ErrorCode.USERNAME_TAKEN, "Bu kullanıcı adı alınmış.");
    }

    private static String hash(String secret) {
        return BCrypt.hashpw(secret, BCrypt.gensalt(10));
    }

    /** Codes are shown as XXXX-XXXX-XXXX; accept them with any case or separators. */
    static String normalizeCode(String code) {
        return code.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    static String newRecoveryCode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }
}
