package fr.xephi.authme.listener;

import fr.xephi.authme.events.LoginEvent;
import fr.xephi.authme.events.LogoutEvent;
import fr.xephi.authme.events.RegisterEvent;
import fr.xephi.authme.settings.properties.RegistrationSettings;
import fr.xephi.authme.service.CommonService;
import fr.xephi.authme.service.ValidationService;
import net.kyori.adventure.bossbar.BossBar;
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

import javax.inject.Inject;
import java.time.Duration;
import java.net.URI;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Paper-only visual layer for the unauthenticated login state.
 *
 * <p>The actual form and authentication commands remain owned by AuthMe's existing
 * dialog/core services. This listener only owns transient presentation state.</p>
 */
public final class PaperCinematicLoginListener implements Listener {

    private static final UUID RESOURCE_PACK_ID = UUID.fromString("adfbc31d-c45a-4ff9-a036-70910e71e5e5");

    private static final Component BRAND = Component.text("RAIN LOGIN", NamedTextColor.WHITE)
        .decorate(TextDecoration.BOLD);
    private static final Component SUBTITLE = Component.text("身份验证中  •  请完成登录", NamedTextColor.GRAY);
    private static final Component ACTION = Component.text("▰  登录界面已锁定  |  输入 /login 或使用对话框", NamedTextColor.DARK_GRAY);

    private final Map<UUID, BossBar> bars = new ConcurrentHashMap<>();

    @Inject
    private ListenerService listenerService;

    @Inject
    private ValidationService validationService;

    @Inject
    private CommonService commonService;

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (shouldShow(player)) {
            show(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogin(LoginEvent event) {
        clear(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegister(RegisterEvent event) {
        clear(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogout(LogoutEvent event) {
        if (shouldShow(event.getPlayer())) {
            show(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        clear(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        if (!RESOURCE_PACK_ID.equals(event.getID()) || !bars.containsKey(event.getPlayer().getUniqueId())) {
            return;
        }

        if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            event.getPlayer().sendActionBar(Component.text("登录画面资源已就绪", NamedTextColor.GRAY));
        } else if (event.getStatus() == PlayerResourcePackStatusEvent.Status.DECLINED
            || event.getStatus() == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD
            || event.getStatus() == PlayerResourcePackStatusEvent.Status.INVALID_URL
            || event.getStatus() == PlayerResourcePackStatusEvent.Status.FAILED_RELOAD) {
            event.getPlayer().sendActionBar(Component.text("资源包不可用，请使用原版登录界面", NamedTextColor.YELLOW));
        }
    }

    private boolean shouldShow(Player player) {
        return player.isOnline()
            && !validationService.isUnrestricted(player.getName())
            && listenerService.shouldCancelEvent(player);
    }

    private void show(Player player) {
        UUID id = player.getUniqueId();
        if (bars.containsKey(id)) {
            return;
        }

        player.showTitle(Title.title(
            BRAND,
            SUBTITLE,
            Title.Times.times(Duration.ofMillis(450), Duration.ofSeconds(4), Duration.ofMillis(650))));
        player.sendActionBar(ACTION);

        sendResourcePack(player);

        BossBar bar = BossBar.bossBar(
            Component.text("AUTHENTICATION REQUIRED", NamedTextColor.GRAY),
            1.0f,
            BossBar.Color.WHITE,
            BossBar.Overlay.NOTCHED_10);
        bars.put(id, bar);
        player.showBossBar(bar);
    }

    private void sendResourcePack(Player player) {
        String url = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL).trim();
        if (url.isEmpty()) {
            return;
        }

        try {
            URI uri = URI.create(url);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null) {
                return;
            }
        } catch (IllegalArgumentException ignored) {
            return;
        }

        String hash = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_HASH).trim();
        if (!hash.isEmpty() && !hash.matches("(?i)[0-9a-f]{40}")) {
            return;
        }

        boolean required = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_REQUIRED);
        player.setResourcePack(RESOURCE_PACK_ID, url, hash,
            Component.text("正在加载登录画面资源", NamedTextColor.GRAY), required);
    }

    private void clear(Player player, boolean showSuccess) {
        BossBar bar = bars.remove(player.getUniqueId());
        if (bar != null) {
            player.hideBossBar(bar);
        }
        player.clearTitle();
        player.sendActionBar(Component.empty());
        if (showSuccess && player.isOnline()) {
            player.showTitle(Title.title(
                Component.text("ACCESS GRANTED", NamedTextColor.WHITE).decorate(TextDecoration.BOLD),
                Component.text("欢迎回来", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(150), Duration.ofSeconds(1), Duration.ofMillis(700))));
        }
    }
}
