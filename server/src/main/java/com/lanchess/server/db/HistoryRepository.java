package com.lanchess.server.db;

import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.Termination;
import com.lanchess.common.protocol.Json;
import com.lanchess.common.protocol.ProfileMessages.EloPoint;
import com.lanchess.common.protocol.ProfileMessages.GameSummary;
import com.lanchess.common.protocol.ProfileMessages.Replay;
import com.lanchess.common.protocol.ProfileMessages.ReplayMove;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Read-only queries over finished games. */
public final class HistoryRepository {
    private final Database db;

    public HistoryRepository(Database db) {
        this.db = db;
    }

    /** @param showElo whether rating changes may be revealed (false while the user is unranked) */
    public List<GameSummary> recentGames(long userId, int limit, boolean showElo) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    SELECT g.id, w.username AS wn, b.username AS bn, g.white_id, g.result, g.termination, g.rated,
                           g.base_sec, g.inc_sec, g.ended_at, g.white_elo_before, g.white_elo_after,
                           g.black_elo_before, g.black_elo_after
                    FROM games g JOIN users w ON w.id = g.white_id JOIN users b ON b.id = g.black_id
                    WHERE (g.white_id = ? OR g.black_id = ?) AND g.ended_at IS NOT NULL
                    ORDER BY g.ended_at DESC LIMIT ?""")) {
                ps.setLong(1, userId);
                ps.setLong(2, userId);
                ps.setInt(3, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    List<GameSummary> out = new ArrayList<>();
                    while (rs.next()) {
                        boolean white = rs.getLong("white_id") == userId;
                        boolean rated = rs.getInt("rated") == 1;
                        Integer delta = null;
                        if (rated && showElo) {
                            delta = white ? rs.getInt("white_elo_after") - rs.getInt("white_elo_before")
                                    : rs.getInt("black_elo_after") - rs.getInt("black_elo_before");
                        }
                        out.add(new GameSummary(rs.getLong("id"), rs.getString("wn"), rs.getString("bn"),
                                rs.getString("result"), Termination.valueOf(rs.getString("termination")), rated,
                                timeLabel(rs.getInt("base_sec"), rs.getInt("inc_sec")), rs.getLong("ended_at"), delta));
                    }
                    return out;
                }
            }
        }
    }

    public List<EloPoint> eloHistory(long userId) throws SQLException {
        synchronized (db) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT at, after FROM elo_history WHERE user_id = ? ORDER BY at")) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<EloPoint> out = new ArrayList<>();
                    while (rs.next()) out.add(new EloPoint(rs.getLong("at"), rs.getInt("after")));
                    return out;
                }
            }
        }
    }

    public Optional<Replay> replay(long gameId) throws SQLException {
        synchronized (db) {
            Replay base;
            try (PreparedStatement ps = db.connection().prepareStatement("""
                    SELECT g.*, w.username AS wn, b.username AS bn
                    FROM games g JOIN users w ON w.id = g.white_id JOIN users b ON b.id = g.black_id
                    WHERE g.id = ? AND g.ended_at IS NOT NULL""")) {
                ps.setLong(1, gameId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return Optional.empty();
                    base = new Replay(gameId, rs.getString("wn"), rs.getString("bn"),
                            Json.decode(rs.getString("settings_json"), GameSettings.class), rs.getString("result"),
                            Termination.valueOf(rs.getString("termination")), rs.getLong("started_at"),
                            List.of(), rs.getString("pgn"));
                }
            }
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT uci, san, fen_after, white_ms, black_ms FROM moves WHERE game_id = ? ORDER BY ply")) {
                ps.setLong(1, gameId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<ReplayMove> moves = new ArrayList<>();
                    while (rs.next()) {
                        moves.add(new ReplayMove(rs.getString("uci"), rs.getString("san"), rs.getString("fen_after"),
                                rs.getLong("white_ms"), rs.getLong("black_ms")));
                    }
                    return Optional.of(new Replay(base.gameId(), base.white(), base.black(), base.settings(),
                            base.result(), base.termination(), base.startedAt(), moves, base.pgn()));
                }
            }
        }
    }

    /** Ranked players by rating. */
    public List<UserRecord> leaderboard(UserRepository users, int limit) throws SQLException {
        List<UserRecord> all = new ArrayList<>(users.findAll());
        all.removeIf(u -> !u.ranked());
        all.sort((a, b) -> Integer.compare(b.elo(), a.elo()));
        return all.size() > limit ? all.subList(0, limit) : all;
    }

    private static String timeLabel(int base, int inc) {
        String b = base % 60 == 0 ? String.valueOf(base / 60) : String.format("%.1f", base / 60.0);
        return b + "+" + inc;
    }
}
