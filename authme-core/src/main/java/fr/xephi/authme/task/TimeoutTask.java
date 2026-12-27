package fr.xephi.authme.task;

import fr.xephi.authme.data.auth.PlayerCache;
import org.bukkit.entity.Player;

/**
 * Kicks a player if he hasn't logged in (scheduled to run after a configured delay).
 */
public class TimeoutTask implements Runnable {

    private final Player player;
    private final String message;
    private final PlayerCache playerCache;
    private final Runnable beforeKick;

    /**
     * Constructor for TimeoutTask.
     *
     * @param player the player to check
     * @param message the kick message
     * @param playerCache player cache instance
     */
    public TimeoutTask(Player player, String message, PlayerCache playerCache) {
        this(player, message, playerCache, null);
    }

    /**
     * Constructor with an action that runs before the player is kicked, e.g. to record the timeout.
     *
     * @param player the player to check
     * @param message the kick message
     * @param playerCache player cache instance
     * @param beforeKick action to run once when the timeout actually kicks the player, may be null
     */
    public TimeoutTask(Player player, String message, PlayerCache playerCache, Runnable beforeKick) {
        this.message = message;
        this.player = player;
        this.playerCache = playerCache;
        this.beforeKick = beforeKick;
    }

    @Override
    public void run() {
        if (!playerCache.isAuthenticated(player.getName())) {
            if (beforeKick != null) {
                beforeKick.run();
            }
            player.kickPlayer(message);
        }
    }
}
