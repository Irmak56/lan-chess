package com.lanchess.common.model;

/**
 * Public view of a player. elo and title are null while the player is unranked.
 */
public record UserInfo(
        long id,
        String username,
        boolean ranked,
        Integer elo,
        String title,
        int wins,
        int losses,
        int draws,
        int ratedGames,
        PlayerStatus status) {

    public UserInfo withStatus(PlayerStatus newStatus) {
        return new UserInfo(id, username, ranked, elo, title, wins, losses, draws, ratedGames, newStatus);
    }
}
