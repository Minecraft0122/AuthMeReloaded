package fr.xephi.authme.service;

import fr.xephi.authme.data.auth.ClientType;
import fr.xephi.authme.data.auth.PlayerAuth;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.geysermc.floodgate.api.FloodgateApi;

import javax.inject.Inject;
import java.util.UUID;

/** Optional Floodgate integration. Never guesses a client's edition from its name. */
public class FloodgateService {

    private final ClientDetector detector;

    @Inject
    FloodgateService() {
        this(loadDetector());
    }

    FloodgateService(ClientDetector detector) {
        this.detector = detector;
    }

    public boolean isAvailable() {
        return detector != null;
    }

    public ClientType getClientType(Player player) {
        if (detector == null) {
            return ClientType.UNKNOWN;
        }
        return detector.isBedrockPlayer(player.getUniqueId()) ? ClientType.BEDROCK : ClientType.JAVA;
    }

    public ClientType getStoredClientType(PlayerAuth auth) {
        if (auth == null) {
            return ClientType.UNKNOWN;
        }
        if (auth.getClientType() != ClientType.UNKNOWN) {
            return auth.getClientType();
        }
        // isFloodgatePlayer only works online. The ID API can recover old, unlinked Bedrock accounts.
        if (detector != null && auth.getUuid() != null && detector.isBedrockId(auth.getUuid())) {
            return ClientType.BEDROCK;
        }
        return ClientType.UNKNOWN;
    }

    public void recordClientType(PlayerAuth auth, Player player) {
        // Preserve the original edition of linked accounts when they log in from the other client.
        if (auth.getClientType() == ClientType.UNKNOWN) {
            auth.setClientType(getClientType(player));
        }
    }

    private static ClientDetector loadDetector() {
        if (!Bukkit.getPluginManager().isPluginEnabled("floodgate")) {
            return null;
        }
        // Keep optional API linkage inside this adapter, so AuthMe also loads without Floodgate.
        try {
            return new FloodgateDetector();
        } catch (LinkageError | IllegalStateException e) {
            return null;
        }
    }

    interface ClientDetector {
        boolean isBedrockPlayer(UUID uuid);

        boolean isBedrockId(UUID uuid);
    }

    private static final class FloodgateDetector implements ClientDetector {
        private final FloodgateApi api = FloodgateApi.getInstance();

        private FloodgateDetector() {
            if (api == null) {
                throw new IllegalStateException("Floodgate API is not initialized");
            }
        }

        @Override
        public boolean isBedrockPlayer(UUID uuid) {
            return api.isFloodgatePlayer(uuid);
        }

        @Override
        public boolean isBedrockId(UUID uuid) {
            return api.isFloodgateId(uuid);
        }
    }
}
