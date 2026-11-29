package fr.xephi.authme.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CinematicClientVersionTest {
    @Test
    void nativeModernClientIsAllowedButUnknownTranslatedClientIsSkipped() {
        try (var bukkit = mockStatic(Bukkit.class)) {
            PluginManager plugins = mock(PluginManager.class);
            bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
            Player player = mock(Player.class);
            var gate = new CinematicClientVersion();
            assertTrue(gate.supportsCinematic(player));
            when(plugins.isPluginEnabled("ViaVersion")).thenReturn(true);
            // Via API is absent from this test runtime, so version resolution fails closed.
            assertFalse(gate.supportsCinematic(player));
        }
    }
}
