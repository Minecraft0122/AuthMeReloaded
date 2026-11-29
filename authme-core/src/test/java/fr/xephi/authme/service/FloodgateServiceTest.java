package fr.xephi.authme.service;

import fr.xephi.authme.data.auth.ClientType;
import fr.xephi.authme.data.auth.PlayerAuth;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.geysermc.floodgate.api.FloodgateApi;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FloodgateServiceTest {
    @Test
    void shouldUseApiForLinkedBedrockAndJavaPlayersWithoutNameHeuristics() {
        FloodgateApi api = mock(FloodgateApi.class);
        PluginManager plugins = mock(PluginManager.class);
        Player bedrock = mock(Player.class);
        Player java = mock(Player.class);
        UUID linkedJavaId = UUID.randomUUID();
        UUID javaId = UUID.randomUUID();
        when(bedrock.getUniqueId()).thenReturn(linkedJavaId);
        when(java.getUniqueId()).thenReturn(javaId);
        when(api.isFloodgatePlayer(linkedJavaId)).thenReturn(true);
        when(plugins.isPluginEnabled("floodgate")).thenReturn(true);
        try (var bukkit = mockStatic(Bukkit.class); var floodgate = mockStatic(FloodgateApi.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
            floodgate.when(FloodgateApi::getInstance).thenReturn(api);
            FloodgateService service = new FloodgateService();
            assertTrue(service.isAvailable());
            assertEquals(ClientType.BEDROCK, service.getClientType(bedrock));
            assertEquals(ClientType.JAVA, service.getClientType(java));
            verify(api).isFloodgatePlayer(linkedJavaId);
            verify(api).isFloodgatePlayer(javaId);
        }
    }

    @Test
    void shouldRecoverUnlinkedOfflineBedrockAccountUsingIdApi() {
        FloodgateService.ClientDetector detector = mock(FloodgateService.ClientDetector.class);
        UUID id = UUID.fromString("00000000-0000-0000-0009-01f64c13a040");
        when(detector.isBedrockId(id)).thenReturn(true);
        FloodgateService service = new FloodgateService(detector);
        assertEquals(ClientType.BEDROCK, service.getStoredClientType(PlayerAuth.builder().name("old").uuid(id).build()));
        verify(detector).isBedrockId(id);
    }

    @Test
    void shouldPreservePersistedLinkedIdentityAfterRestartAndClientSwitch() {
        PlayerAuth auth = PlayerAuth.builder().name("linked").uuid(UUID.randomUUID())
            .clientType(ClientType.BEDROCK).build();
        FloodgateService service = new FloodgateService((FloodgateService.ClientDetector) null);
        service.recordClientType(auth, mock(Player.class));
        assertEquals(ClientType.BEDROCK, service.getStoredClientType(auth));
    }

    @Test
    void shouldBackfillUnknownAccountFromAuthenticatedSession() {
        FloodgateService.ClientDetector detector = mock(FloodgateService.ClientDetector.class);
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(detector.isBedrockPlayer(id)).thenReturn(true);
        PlayerAuth auth = PlayerAuth.builder().name("legacy").build();
        new FloodgateService(detector).recordClientType(auth, player);
        assertEquals(ClientType.BEDROCK, auth.getClientType());
    }

    @Test
    void shouldLeaveLegacyIdentityUnknownWithoutApi() {
        PluginManager plugins = mock(PluginManager.class);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
            FloodgateService service = new FloodgateService();
            assertFalse(service.isAvailable());
            assertEquals(ClientType.UNKNOWN, service.getClientType(mock(Player.class)));
            assertEquals(ClientType.UNKNOWN, service.getStoredClientType(PlayerAuth.builder().name(".prefix").build()));
            assertEquals(ClientType.UNKNOWN, service.getStoredClientType(null));
        }
    }

    @Test
    void shouldHandleUninitializedApi() {
        PluginManager plugins = mock(PluginManager.class);
        when(plugins.isPluginEnabled("floodgate")).thenReturn(true);
        try (var bukkit = mockStatic(Bukkit.class); var floodgate = mockStatic(FloodgateApi.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
            floodgate.when(FloodgateApi::getInstance).thenReturn(null);
            assertFalse(new FloodgateService().isAvailable());
        }
    }

    @Test
    void shouldTreatMissingAndInvalidDatabaseTypesAsUnknown() {
        assertEquals(ClientType.UNKNOWN, ClientType.fromDatabase(null));
        assertEquals(ClientType.UNKNOWN, ClientType.fromDatabase("unexpected"));
        assertEquals(ClientType.JAVA, ClientType.fromDatabase("JAVA"));
        assertEquals(ClientType.BEDROCK, ClientType.fromDatabase("BEDROCK"));
    }
}
