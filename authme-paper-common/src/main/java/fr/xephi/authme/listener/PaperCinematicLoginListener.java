package fr.xephi.authme.listener;

import fr.xephi.authme.AuthMe;
import fr.xephi.authme.events.LoginEvent;
import fr.xephi.authme.events.LogoutEvent;
import fr.xephi.authme.events.RegisterEvent;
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

/** Paper/Folia presentation only; authentication and restrictions stay owned by the core. */
public final class PaperCinematicLoginListener implements Listener {

    private static final Component BRAND = Component.text("AUTHME", NamedTextColor.WHITE)
        .decorate(TextDecoration.BOLD);
    private static final Component SUBTITLE = Component.text("请完成登录或注册", NamedTextColor.GRAY);
    private static final Component ACTION = Component.text("请使用登录表单，或输入 /login、/register", NamedTextColor.GRAY);

    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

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
                session.status = ACTION;
                if (session.background != null) {
                    bukkitService.scheduleSyncTaskFromOptionallyAsyncTask(event.getPlayer(), () -> {
                        if (sessions.get(event.getPlayer().getUniqueId()) == session
                            && listenerService.shouldCancelEvent(event.getPlayer())) {
                            PaperDialogHelper.setBackground(event.getPlayer(), session.background);
                        }
                    });
                }
            }
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
                session.status = Component.text("资源包不可用，请使用原版登录表单或命令", NamedTextColor.YELLOW);
                event.getPlayer().showTitle(Title.title(BRAND, SUBTITLE));
            }
            default -> session.status = Component.text("正在加载登录画面资源…", NamedTextColor.GRAY);
        }
        event.getPlayer().sendActionBar(session.status);
    }

    private void start(Player player) {
        if (!player.isOnline() || !commonService.getProperty(RegistrationSettings.CINEMATIC_ENABLED)
            || !listenerService.shouldCancelEvent(player) || sessions.containsKey(player.getUniqueId())
            || !clientVersion.supportsCinematic(player)) {
            return;
        }
        Session session = new Session(player);
        sessions.put(player.getUniqueId(), session);
        player.showTitle(Title.title(BRAND, SUBTITLE,
            Title.Times.times(Duration.ofMillis(450), Duration.ofSeconds(4), Duration.ofMillis(650))));
        player.showBossBar(session.bar);
        player.sendActionBar(ACTION);
        sendResourcePack(session);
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

    private void sendResourcePack(Session session) {
        String url = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL).trim();
        String hash;
        if (url.isEmpty()) {
            CinematicPackHost.Pack hosted = packHost.getPack(session.player);
            if (hosted == null) {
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
                return;
            }
            if (!hash.isEmpty() && !hash.matches("(?i)[0-9a-f]{40}")) {
                return;
            }
            String glyph = commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_GLYPH);
            if (!glyph.isEmpty()) {
                session.background = Component.text(glyph, NamedTextColor.WHITE).font(Key.key(
                    commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_FONT)));
            }
            boolean required = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_REQUIRED);
            // Add only our pack. setResourcePack replaces packs supplied by other plugins.
            session.player.addResourcePack(session.packId, url,
                hash.isEmpty() ? null : HexFormat.of().parseHex(hash), "正在加载登录画面资源", required);
            session.packSent = true;
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning("Invalid cinematic resource pack URL, hash or font: " + exception.getMessage());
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
                Component.text("ACCESS GRANTED", NamedTextColor.WHITE).decorate(TextDecoration.BOLD),
                Component.text("欢迎回来", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(150), Duration.ofSeconds(1), Duration.ofMillis(700))));
        }
    }

    private static final class Session {
        private final Player player;
        private final UUID packId = UUID.randomUUID();
        private final BossBar bar = BossBar.bossBar(SUBTITLE, 1.0f, BossBar.Color.WHITE, BossBar.Overlay.NOTCHED_10);
        private boolean packSent;
        private Component background;
        private Component status = ACTION;
        private CancellableTask task;

        private Session(Player player) {
            this.player = player;
        }
    }
}
