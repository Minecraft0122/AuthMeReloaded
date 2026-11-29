package fr.xephi.authme.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Version gate for this visual layer only; does not implement legacy authentication. */
public class CinematicClientVersion {
    public boolean supportsCinematic(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("ViaVersion")) {
            // Without a protocol translator, a modern Paper server only admits modern clients.
            return true;
        }
        try {
            Class<?> via = Class.forName("com.viaversion.viaversion.api.Via");
            Class<?> api = Class.forName("com.viaversion.viaversion.api.ViaAPI");
            Object instance = via.getMethod("getAPI").invoke(null);
            int protocol = (int) api.getMethod("getPlayerVersion", UUID.class).invoke(instance, player.getUniqueId());
            return protocol >= 772; // Java 1.21.7 / 1.21.8
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            // Unknown translated client: retain command login and skip modern UI packets.
            return false;
        }
    }
}
