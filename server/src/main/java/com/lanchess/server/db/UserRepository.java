package com.lanchess.server.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class UserRepository {
    private final Database db;

    public UserRepository(Database db) {
        this.db = db;
    }

    public static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    public Optional<UserRecord> findByUsername(String username) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement("SELECT * FROM users WHERE username_lower = ?")) {
                ps.setString(1, normalize(username));
                return one(ps);
            }
        }
    }

    public Optional<UserRecord> findById(long id) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement("SELECT * FROM users WHERE id = ?")) {
                ps.setLong(1, id);
                return one(ps);
            }
        }
    }

    public List<UserRecord> findAll() throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement("SELECT * FROM users ORDER BY username_lower");
                 ResultSet rs = ps.executeQuery()) {
                List<UserRecord> list = new ArrayList<>();
                while (rs.next()) list.add(map(rs));
                return list;
            }
        }
    }

    /** @return the new user's id; throws SQLException with a UNIQUE violation if the name is taken. */
    public long insert(String username, String passwordHash, String recoveryHash) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement(
                    "INSERT INTO users(username, username_lower, password_hash, recovery_hash, created_at) "
                            + "VALUES (?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, username);
                ps.setString(2, normalize(username));
                ps.setString(3, passwordHash);
                ps.setString(4, recoveryHash);
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    return keys.getLong(1);
                }
            }
        }
    }

    public void updateCredentials(long id, String passwordHash, String recoveryHash) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement(
                    "UPDATE users SET password_hash = ?, recovery_hash = ? WHERE id = ?")) {
                ps.setString(1, passwordHash);
                ps.setString(2, recoveryHash);
                ps.setLong(3, id);
                ps.executeUpdate();
            }
        }
    }

    private Connection conn() {
        return db.connection();
    }

    private static Optional<UserRecord> one(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? Optional.of(map(rs)) : Optional.empty();
        }
    }

    private static UserRecord map(ResultSet rs) throws SQLException {
        return new UserRecord(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("password_hash"),
                rs.getString("recovery_hash"),
                rs.getInt("elo"),
                rs.getInt("decisive_rated_count"),
                rs.getInt("rated_count"),
                rs.getInt("wins"),
                rs.getInt("losses"),
                rs.getInt("draws"),
                rs.getLong("created_at"));
    }
}
