package fr.xephi.authme.listener;

import fr.xephi.authme.AuthMe;
import fr.xephi.authme.events.LoginEvent;
import fr.xephi.authme.events.LogoutEvent;
import fr.xephi.authme.events.RegisterEvent;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.platform.PaperDialogHelper;
import fr.xephi.authme.service.BukkitService;
import fr.xephi.authme.service.CancellableTask;
import fr.xephi.authme.service.CommonService;
import fr.xephi.authme.settings.properties.RegistrationSettings;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.server.PluginDisableEvent;

import javax.inject.Inject;
import java.net.URI;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Paper/Folia presentation only; authentication and restrictions stay owned by the core. */
public final class PaperCinematicLoginListener implements Listener {

    /** Maximum wait for a resource pack status before the login dialog is shown without the background. */
    private static final long PACK_WAIT_TIMEOUT_TICKS = 300L;

    private static final Component BRAND = Component.text("AUTHME", NamedTextColor.WHITE)
        .decorate(TextDecoration.BOLD);
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.legacySection();

    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicBoolean warnedUnreachablePackHost = new AtomicBoolean();

    @Inject
    private ListenerService listenerService;
    @Inject
    private CommonService commonService;
    @Inject
    private BukkitService bukkitService;
    @Inject
    private AuthMe plugin;
    @Inject
    private CinematicPackHost packHost;
    @Inject
    private CinematicClientVersion clientVersion;

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        // Let AuthMe's join/session restoration settle; also avoids sending HUD before world placement.
        Player player = event.getPlayer();
        if (shouldPresentCinematic(player)) {
            // The client reloads resources for the pack and drops any dialog opened before that finishes,
            // so the login dialog has to wait for the pack outcome.
            PaperDialogHelper.markPackPending(player);
        }
        bukkitService.scheduleSyncDelayedTask(player, () -> start(player), 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogin(LoginEvent event) {
        clear(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegister(RegisterEvent event) {
        // Registration may still require a login or email confirmation.
        bukkitService.scheduleSyncDelayedTask(event.getPlayer(), () -> {
            if (!listenerService.shouldCancelEvent(event.getPlayer())) {
                clear(event.getPlayer(), true);
            }
        }, 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogout(LogoutEvent event) {
        bukkitService.scheduleSyncDelayedTask(event.getPlayer(), () -> start(event.getPlayer()), 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        clear(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDisable(PluginDisableEvent event) {
        if (event.getPlugin() == plugin) {
            packHost.close();
            for (Session session : sessions.values()) {
                // Only audience packets and task cancellation; no world/entity state is mutated here.
                // Scheduling a new task is not possible once the plugin is disabling.
                clear(session.player, false);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        Session session = sessions.get(event.getPlayer().getUniqueId());
        if (session == null || !session.packId.equals(event.getID()) || !session.packSent) {
            return;
        }
        if (!listenerService.shouldCancelEvent(event.getPlayer())) {
            clear(event.getPlayer(), false);
            return;
        }
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                session.status = session.action;
                bukkitService.scheduleSyncTaskFromOptionallyAsyncTask(event.getPlayer(), () -> {
                    if (sessions.get(event.getPlayer().getUniqueId()) == session
                        && listenerService.shouldCancelEvent(event.getPlayer())) {
                        if (session.background != null) {
                            PaperDialogHelper.setBackground(event.getPlayer(), session.background);
                        }
                        PaperDialogHelper.releaseDeferred(event.getPlayer());
                    }
                });
            }
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
                session.status = translated(event.getPlayer(), MessageKey.CINEMATIC_PACK_UNAVAILABLE);
                event.getPlayer().showTitle(Title.title(BRAND, session.subtitle));
                // The pack will never provide a background, so stop waiting and let the player log in.
                PaperDialogHelper.releaseDeferred(event.getPlayer());
            }
            default -> session.status = translated(event.getPlayer(), MessageKey.CINEMATIC_LOADING);
        }
        event.getPlayer().sendActionBar(session.status);
    }

    private void start(Player player) {
        if (!shouldPresentCinematic(player) || sessions.containsKey(player.getUniqueId())) {
            PaperDialogHelper.releaseDeferred(player);
            return;
        }
        Session session = new Session(player,
            translated(player, MessageKey.CINEMATIC_SUBTITLE),
            translated(player, MessageKey.CINEMATIC_ACTION));
        sessions.put(player.getUniqueId(), session);
        player.showTitle(Title.title(BRAND, session.subtitle,
            Title.Times.times(Duration.ofMillis(450), Duration.ofSeconds(4), Duration.ofMillis(650))));
        player.showBossBar(session.bar);
        player.sendActionBar(session.action);
        sendResourcePack(session);
        if (!session.packSent) {
            // Nothing to wait for; do not leave the login dialog deferred.
            PaperDialogHelper.releaseDeferred(player);
        } else {
            bukkitService.runTaskLater(player, () -> {
                if (sessions.get(player.getUniqueId()) == session && listenerService.shouldCancelEvent(player)) {
                    PaperDialogHelper.releaseDeferred(player);
                }
            }, PACK_WAIT_TIMEOUT_TICKS);
        }
        session.task = bukkitService.runTaskTimer(player, () -> {
            if (sessions.get(player.getUniqueId()) != session) {
                return;
            }
            if (!player.isOnline() || !commonService.getProperty(RegistrationSettings.CINEMATIC_ENABLED)) {
                clear(player, false);
            } else if (!listenerService.shouldCancelEvent(player)) {
                clear(player, true);
            } else {
                player.sendActionBar(session.status);
            }
        }, 20L, 20L);
    }

    /** Whether this player gets the cinematic presentation, and therefore has to wait for the pack. */
    private boolean shouldPresentCinematic(Player player) {
        return player.isOnline()
            && commonService.getProperty(RegistrationSettings.CINEMATIC_ENABLED)
            && listenerService.shouldCancelEvent(player)
            && clientVersion.supportsCinematic(player);
    }

    private void sendResourcePack(Session session) {
        String url = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL).trim();
        String hash;
        if (url.isEmpty()) {
            CinematicPackHost.Pack hosted = packHost.getPack(session.player);
            if (hosted == null) {
                plugin.getLogger().finer(() -> "No cinematic resource pack URL available for "
                    + session.player.getName() + "; check settings.registration.cinematicUi.resourcePack");
                return;
            }
            url = hosted.url();
            hash = hosted.sha1();
        } else {
            hash = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_HASH).trim();
        }
        try {
            URI uri = URI.create(url);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null) {
                plugin.getLogger().warning("Cinematic resource pack URL '" + url
                    + "' is not an absolute http(s) URL; no pack is sent.");
                return;
            }
            if (!hash.isEmpty() && !hash.matches("(?i)[0-9a-f]{40}")) {
                plugin.getLogger().warning("Cinematic resource pack SHA-1 '" + hash
                    + "' is not 40 hexadecimal characters; no pack is sent.");
                return;
            }
            warnIfLoopbackHostIsUnreachable(session.player, url);
            String glyph = commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_GLYPH);
            if (!glyph.isEmpty()) {
                session.background = Component.text(glyph, NamedTextColor.WHITE).font(Key.key(
                    commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_FONT)));
            }
            boolean required = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_REQUIRED);
            String packUrl = url;
            plugin.getLogger().fine(() -> "Sending cinematic resource pack " + packUrl
                + " to " + session.player.getName());
            // Add only our pack. setResourcePack replaces packs supplied by other plugins.
            session.player.addResourcePack(session.packId, packUrl,
                hash.isEmpty() ? null : HexFormat.of().parseHex(hash),
                commonService.retrieveSingleMessage(session.player, MessageKey.CINEMATIC_PACK_PROMPT), required);
            session.packSent = true;
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning("Invalid cinematic resource pack URL, hash or font: " + exception.getMessage());
        }
    }

    /**
     * A pack URL pointing at this machine's loopback interface can never be downloaded by a remote client,
     * which is the usual symptom of a proxy or tunnel that is not told a public download URL.
     */
    private void warnIfLoopbackHostIsUnreachable(Player player, String url) {
        String host = URI.create(url).getHost();
        if (host == null || !(host.equalsIgnoreCase("localhost") || host.startsWith("127.")
            || host.equals("::1") || host.equals("[::1]"))) {
            return;
        }
        if (player.getAddress() == null || player.getAddress().getAddress() == null
            || player.getAddress().getAddress().isLoopbackAddress()) {
            return;
        }
        if (warnedUnreachablePackHost.compareAndSet(false, true)) {
            plugin.getLogger().warning("Cinematic resource pack URL " + url
                + " points at loopback but the player connects remotely, so the client cannot download it."
                + " Set settings.registration.cinematicUi.resourcePack.host.publicUrl"
                + " (for example http://play.example.com:8088).");
        }
    }

    private void clear(Player player, boolean showSuccess) {
        PaperDialogHelper.clearPresentation(player);
        Session session = sessions.remove(player.getUniqueId());
        if (session == null) {
            return;
        }
        if (session.task != null) {
            session.task.cancel();
        }
        player.hideBossBar(session.bar);
        player.clearTitle();
        player.sendActionBar(Component.empty());
        if (session.packSent) {
            player.removeResourcePack(session.packId);
        }
        if (showSuccess && player.isOnline()) {
            player.showTitle(Title.title(
                translated(player, MessageKey.CINEMATIC_ACCESS_GRANTED),
                translated(player, MessageKey.CINEMATIC_WELCOME_BACK),
                Title.Times.times(Duration.ofMillis(150), Duration.ofSeconds(1), Duration.ofMillis(700))));
        }
    }

    private Component translated(Player player, MessageKey key) {
        return LEGACY_SERIALIZER.deserialize(commonService.retrieveSingleMessage(player, key));
    }

    private static final class Session {
        private final Player player;
        private final UUID packId = UUID.randomUUID();
        private final Component subtitle;
        private final Component action;
        private final BossBar bar;
        private boolean packSent;
        private Component background;
        private Component status;
        private CancellableTask task;

        private Session(Player player, Component subtitle, Component action) {
            this.player = player;
            this.subtitle = subtitle;
            this.action = action;
            this.status = action;
            this.bar = BossBar.bossBar(subtitle, 1.0f, BossBar.Color.WHITE, BossBar.Overlay.NOTCHED_10);
        }
    }
}
