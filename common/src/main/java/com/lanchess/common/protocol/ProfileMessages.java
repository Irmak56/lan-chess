package com.lanchess.common.protocol;

import com.lanchess.common.model.GameSettings;
import com.lanchess.common.model.Termination;
import com.lanchess.common.model.UserInfo;

import java.util.List;

/** Profiles, game history, replays and the leaderboard. */
public final class ProfileMessages {
    private ProfileMessages() {}

    public record UserRef(long userId) {}

    public record GameRef(long gameId) {}

    /** One finished game as seen from the profile owner's side. eloDelta is null for casual or hidden ratings. */
    public record GameSummary(long gameId, String white, String black, String result, Termination termination,
                              boolean rated, String timeLabel, long endedAt, Integer eloDelta) {}

    public record EloPoint(long at, int elo) {}

    /** eloHistory is empty while the player is unranked. */
    public record Profile(UserInfo user, long memberSince, List<EloPoint> eloHistory, List<GameSummary> games) {}

    public record ReplayMove(String uci, String san, String fenAfter, long whiteMs, long blackMs) {}

    public record Replay(long gameId, String white, String black, GameSettings settings, String result,
                         Termination termination, long startedAt, List<ReplayMove> moves, String pgn) {}

    public record Leaderboard(List<UserInfo> players) {}
}
