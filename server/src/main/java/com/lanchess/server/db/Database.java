package com.lanchess.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Single SQLite connection. All state changes run on the server event loop thread,
 * so one connection is enough; methods are synchronized for the few off-loop readers.
 */
public final class Database implements AutoCloseable {
    private final Connection conn;

    public Database(String path) throws SQLException {
        this.conn = DriverManager.getConnection("jdbc:sqlite:" + path);
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("PRAGMA journal_mode = WAL");
        }
        migrate();
    }

    public Connection connection() {
        return conn;
    }

    private void migrate() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                        id                   INTEGER PRIMARY KEY AUTOINCREMENT,
                        username             TEXT NOT NULL,
                        username_lower       TEXT NOT NULL UNIQUE,
                        password_hash        TEXT NOT NULL,
                        recovery_hash        TEXT NOT NULL,
                        elo                  INTEGER NOT NULL DEFAULT 1200,
                        decisive_rated_count INTEGER NOT NULL DEFAULT 0,
                        rated_count          INTEGER NOT NULL DEFAULT 0,
                        wins                 INTEGER NOT NULL DEFAULT 0,
                        losses               INTEGER NOT NULL DEFAULT 0,
                        draws                INTEGER NOT NULL DEFAULT 0,
                        created_at           INTEGER NOT NULL
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS games (
                        id                INTEGER PRIMARY KEY AUTOINCREMENT,
                        white_id          INTEGER NOT NULL REFERENCES users(id),
                        black_id          INTEGER NOT NULL REFERENCES users(id),
                        rated             INTEGER NOT NULL,
                        base_sec          INTEGER NOT NULL,
                        inc_sec           INTEGER NOT NULL,
                        color_mode        TEXT NOT NULL,
                        settings_json     TEXT NOT NULL,
                        result            TEXT,
                        termination       TEXT,
                        pgn               TEXT,
                        white_elo_before  INTEGER,
                        white_elo_after   INTEGER,
                        black_elo_before  INTEGER,
                        black_elo_after   INTEGER,
                        started_at        INTEGER NOT NULL,
                        ended_at          INTEGER
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS moves (
                        game_id   INTEGER NOT NULL REFERENCES games(id),
                        ply       INTEGER NOT NULL,
                        uci       TEXT NOT NULL,
                        san       TEXT NOT NULL,
                        fen_after TEXT NOT NULL,
                        white_ms  INTEGER NOT NULL,
                        black_ms  INTEGER NOT NULL,
                        at        INTEGER NOT NULL,
                        PRIMARY KEY (game_id, ply)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS elo_history (
                        user_id INTEGER NOT NULL REFERENCES users(id),
                        game_id INTEGER NOT NULL REFERENCES games(id),
                        before  INTEGER NOT NULL,
                        after   INTEGER NOT NULL,
                        at      INTEGER NOT NULL
                    )""");
            st.execute("CREATE INDEX IF NOT EXISTS idx_games_white ON games(white_id)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_games_black ON games(black_id)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_elo_user ON elo_history(user_id)");
        }
    }

    @Override
    public synchronized void close() throws SQLException {
        conn.close();
    }
}
