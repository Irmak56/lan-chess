package com.lanchess.server.auth;

import com.lanchess.common.protocol.ErrorCode;
import com.lanchess.server.ServiceException;
import com.lanchess.server.net.ClientConnection;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Which user is logged in on which connection. One session per account. Event-loop only. */
public final class SessionManager {
    private final Map<Long, ClientConnection> byUser = new HashMap<>();

    public void bind(long userId, ClientConnection conn) {
        if (conn.userId() != null) {
            throw new ServiceException(ErrorCode.ALREADY_LOGGED_IN, "Bu bağlantıda zaten giriş yapılmış.");
        }
        if (byUser.containsKey(userId)) {
            throw new ServiceException(ErrorCode.SESSION_ACTIVE,
                    "Bu hesap şu anda başka bir yerde açık. Aynı hesapla ikinci kez giriş yapılamaz.");
        }
        byUser.put(userId, conn);
        conn.setUserId(userId);
    }

    /** @return the user that was logged in on this connection, if any. */
    public Optional<Long> unbind(ClientConnection conn) {
        Long userId = conn.userId();
        if (userId == null) return Optional.empty();
        byUser.remove(userId, conn);
        conn.setUserId(null);
        return Optional.of(userId);
    }

    public Optional<ClientConnection> connectionOf(long userId) {
        return Optional.ofNullable(byUser.get(userId));
    }

    public boolean isOnline(long userId) {
        return byUser.containsKey(userId);
    }

    public Collection<ClientConnection> all() {
        return Collections.unmodifiableCollection(byUser.values());
    }
}
