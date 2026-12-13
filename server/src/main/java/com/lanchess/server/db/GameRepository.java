package com.lanchess.server.db;

import com.lanchess.common.model.GameSettings;
import com.lanchess.common.protocol.Json;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Games, their moves, and the end-of-game write (result, ratings, stats, elo history). */
public final class GameRepository {
    private final Database db;

    public GameRepository(Database db) {
        this.db = db;
    }

    public long insertGame(long whiteId, long blackId, GameSettings s, long startedAt) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement(
                    "INSERT INTO games(white_id, black_id, rated, base_sec, inc_sec, color_mode, settings_json, started_at) "
                            + "VALUES (?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, whiteId);
                ps.setLong(2, blackId);
                ps.setInt(3, s.rated() ? 1 : 0);
                ps.setInt(4, s.baseSec());
                ps.setInt(5, s.incSec());
                ps.setString(6, s.effectiveColor().name());
                ps.setString(7, Json.encode(s));
                ps.setLong(8, startedAt);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    return keys.getLong(1);
                }
            }
        }
    }

    public void insertMove(long gameId, int ply, String uci, String san, String fenAfter,
                           long whiteMs, long blackMs, long at) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement(
                    "INSERT OR REPLACE INTO moves(game_id, ply, uci, san, fen_after, white_ms, black_ms, at) "
                            + "VALUES (?,?,?,?,?,?,?,?)")) {
                ps.setLong(1, gameId);
                ps.setInt(2, ply);
                ps.setString(3, uci);
                ps.setString(4, san);
                ps.setString(5, fenAfter);
                ps.setLong(6, whiteMs);
                ps.setLong(7, blackMs);
                ps.setLong(8, at);
                ps.executeUpdate();
            }
        }
    }

    /** Removes plies >= fromPly (takeback). */
    public void deleteMovesFrom(long gameId, int fromPly) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = conn().prepareStatement("DELETE FROM moves WHERE game_id = ? AND ply >= ?")) {
                ps.setLong(1, gameId);
                ps.setInt(2, fromPly);
                ps.executeUpdate();
            }
        }
    }

    /** Per-player effect of a finished game. newElo == oldElo for casual games. */
    public record PlayerResult(long userId, int oldElo, int newElo, boolean rated, double score) {}

    /** Writes the result and updates both players in one transaction. */
    public void finishGame(long gameId, String result, String termination, String pgn, long endedAt,
                           PlayerResult white, PlayerResult black) throws SQLException {
        synchronized (db) {
            Connection c = conn();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE games SET result=?, termination=?, pgn=?, ended_at=?, white_elo_before=?, "
                                + "white_elo_after=?, black_elo_before=?, black_elo_after=? WHERE id=?")) {
                    ps.setString(1, result);
                    ps.setString(2, termination);
                    ps.setString(3, pgn);
                    ps.setLong(4, endedAt);
                    ps.setInt(5, white.oldElo());
                    ps.setInt(6, white.newElo());
                    ps.setInt(7, black.oldElo());
                    ps.setInt(8, black.newElo());
                    ps.setLong(9, gameId);
                    ps.executeUpdate();
                }
                for (PlayerResult p : new PlayerResult[]{white, black}) {
                    boolean decisive = p.score() != 0.5;
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE users SET elo=?, rated_count=rated_count+?, decisive_rated_count=decisive_rated_count+?, "
                                    + "wins=wins+?, losses=losses+?, draws=draws+? WHERE id=?")) {
                        ps.setInt(1, p.newElo());
                        ps.setInt(2, p.rated() ? 1 : 0);
                        ps.setInt(3, p.rated() && decisive ? 1 : 0);
                        ps.setInt(4, p.score() == 1.0 ? 1 : 0);
                        ps.setInt(5, p.score() == 0.0 ? 1 : 0);
                        ps.setInt(6, p.score() == 0.5 ? 1 : 0);
                        ps.setLong(7, p.userId());
                        ps.executeUpdate();
                    }
                    if (p.rated()) {
                        try (PreparedStatement ps = c.prepareStatement(
                                "INSERT INTO elo_history(user_id, game_id, before, after, at) VALUES (?,?,?,?,?)")) {
                            ps.setLong(1, p.userId());
                            ps.setLong(2, gameId);
                            ps.setInt(3, p.oldElo());
                            ps.setInt(4, p.newElo());
                            ps.setLong(5, endedAt);
                            ps.executeUpdate();
                        }
                    }
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private Connection conn() {
        return db.connection();
    }
}
