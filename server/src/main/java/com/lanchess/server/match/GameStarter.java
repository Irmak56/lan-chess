package com.lanchess.server.match;

import com.lanchess.common.model.GameSettings;

/** Starts a real game once two players are matched. Implemented by the game service. */
public interface GameStarter {
    void start(GameSettings settings, long hostId, long opponentId);
}
