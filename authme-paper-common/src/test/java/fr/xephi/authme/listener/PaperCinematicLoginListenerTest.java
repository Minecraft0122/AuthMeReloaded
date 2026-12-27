package fr.xephi.authme.listener;

import fr.xephi.authme.AuthMe;
import fr.xephi.authme.events.LoginEvent;
import fr.xephi.authme.events.RegisterEvent;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.platform.PaperDialogHelper;
import fr.xephi.authme.service.BukkitService;
import fr.xephi.authme.service.CancellableTask;
import fr.xephi.authme.service.CommonService;
import fr.xephi.authme.settings.properties.RegistrationSettings;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaperCinematicLoginListenerTest {
    @InjectMocks private PaperCinematicLoginListener listener;
    @Mock private ListenerService listenerService;
    @Mock private CommonService commonService;
    @Mock private BukkitService bukkitService;
    @Mock private AuthMe plugin;
    @Mock private Player player;
    @Mock private CancellableTask task;
    @Mock private CinematicPackHost packHost;
    @Mock private CinematicClientVersion clientVersion;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(plugin.getLogger())
            .thenReturn(java.util.logging.Logger.getAnonymousLogger());
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(clientVersion.supportsCinematic(player)).thenReturn(true);
        when(listenerService.shouldCancelEvent(player)).thenReturn(true);
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_ENABLED)).thenReturn(true);
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL)).thenReturn("");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_REQUIRED)).thenReturn(false);
        when(commonService.retrieveSingleMessage(any(CommandSender.class), any(MessageKey.class)))
            .thenReturn("cinematic text");
        doAnswer(invocation -> { invocation.<Runnable>getArgument(1).run(); return null; })
            .when(bukkitService).scheduleSyncDelayedTask(eq(player), any(Runnable.class), anyLong());
        doAnswer(invocation -> { invocation.<Runnable>getArgument(1).run(); return null; })
            .when(bukkitService).scheduleSyncTaskFromOptionallyAsyncTask(eq(player), any(Runnable.class));
        when(bukkitService.runTaskTimer(eq(player), any(Runnable.class), anyLong(), anyLong())).thenReturn(task);
    }

    private void join() {
        listener.onJoin(new PlayerJoinEvent(player, (String) null));
    }

    @Test
    void legacyClientGetsNoCinematicHudOrResourcePack() {
        when(clientVersion.supportsCinematic(player)).thenReturn(false);
        join();
        verify(player, never()).showTitle(any(Title.class));
        verify(player, never()).showBossBar(any(BossBar.class));
        verify(player, never()).addResourcePack(any(), any(), any(), any(), anyBoolean());
        verifyNoInteractions(packHost);
    }

    @Test
    void generatedPackUsesItsActualUrlAndHash() {
        String hash = "1234567890123456789012345678901234567890";
        when(packHost.getPack(player)).thenReturn(new CinematicPackHost.Pack("http://example.com:8088/pack.zip", hash));
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_GLYPH)).thenReturn("");
        join();
        verify(player).addResourcePack(any(UUID.class), eq("http://example.com:8088/pack.zip"),
            eq(java.util.HexFormat.of().parseHex(hash)), any(String.class), eq(false));
    }

    @Test
    void disabledUiDoesNotTouchThePlayerHud() {
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_ENABLED)).thenReturn(false);
        join();
        listener.onLogin(new LoginEvent(player));
        verify(player, never()).showTitle(any(Title.class));
        verify(player, never()).clearTitle();
        verify(player, never()).showBossBar(any(BossBar.class));
    }

    @Test
    void registeringWhileLoginIsStillRequiredKeepsTheUi() {
        join();
        listener.onRegister(new RegisterEvent(player));
        verify(player, never()).hideBossBar(any(BossBar.class));
        listener.onLogin(new LoginEvent(player));
        verify(player).hideBossBar(any(BossBar.class));
        verify(task).cancel();
    }

    @Test
    void staleResourcePackCallbackDoesNotRenderAndQuitOnlyPopsOurPack() {
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL))
            .thenReturn("https://example.com/authme.zip");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_HASH)).thenReturn("");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_GLYPH)).thenReturn("\uE100");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_FONT)).thenReturn("authme:cinematic");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_REQUIRED)).thenReturn(false);
        join();
        var id = org.mockito.ArgumentCaptor.forClass(UUID.class);
        verify(player).addResourcePack(id.capture(), eq("https://example.com/authme.zip"), isNull(),
            any(String.class), eq(false));
        listener.onResourcePackStatus(new PlayerResourcePackStatusEvent(player, UUID.randomUUID(),
            PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED));
        verify(player, times(1)).showTitle(any(Title.class));
        try (var dialogs = mockStatic(PaperDialogHelper.class)) {
            listener.onResourcePackStatus(new PlayerResourcePackStatusEvent(player, id.getValue(),
                PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED));
            dialogs.verify(() -> PaperDialogHelper.setBackground(eq(player), any(Component.class)));
        }
        verify(player, times(1)).showTitle(any(Title.class));
        listener.onQuit(new PlayerQuitEvent(player, (String) null));
        verify(player).removeResourcePack(id.getValue());
        verify(task).cancel();
        listener.onResourcePackStatus(new PlayerResourcePackStatusEvent(player, id.getValue(),
            PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED));
        verify(player, times(1)).showTitle(any(Title.class));
    }

    @Test
    void alreadyAuthenticatedJoinAndLoginDoNotEraseOtherTitles() {
        when(listenerService.shouldCancelEvent(player)).thenReturn(false);
        join();
        listener.onLogin(new LoginEvent(player));
        verify(player, never()).clearTitle();
        verify(player, never()).sendActionBar(any(Component.class));
    }

    @Test
    void warnsOnceWhenTheConfiguredPackUrlIsLoopbackForARemotePlayer() {
        java.util.logging.Logger logger = mock(java.util.logging.Logger.class);
        when(plugin.getLogger()).thenReturn(logger);
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL))
            .thenReturn("http://127.0.0.1:8088/authme-login.zip");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_HASH)).thenReturn("");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_GLYPH)).thenReturn("");
        when(player.getAddress()).thenReturn(new java.net.InetSocketAddress("203.0.113.5", 50000));

        join();

        verify(logger).warning(org.mockito.ArgumentMatchers.contains("points at loopback"));
        verify(player).addResourcePack(any(UUID.class), eq("http://127.0.0.1:8088/authme-login.zip"),
            isNull(), any(String.class), eq(false));
    }

    @Test
    void waitsForTheResourcePackBeforeLettingTheLoginDialogOpen() {
        try (var dialogs = mockStatic(PaperDialogHelper.class)) {
            join();

            dialogs.verify(() -> PaperDialogHelper.markPackPending(player));
            dialogs.verify(() -> PaperDialogHelper.releaseDeferred(player));
        }
    }

    @Test
    void releasesTheWaitingLoginDialogWhenThePackIsDeclined() {
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL))
            .thenReturn("http://play.example.com:8088/pack.zip");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_HASH)).thenReturn("");
        when(commonService.getProperty(RegistrationSettings.CINEMATIC_BACKGROUND_GLYPH)).thenReturn("");
        try (var dialogs = mockStatic(PaperDialogHelper.class)) {
            join();
            var packId = org.mockito.ArgumentCaptor.forClass(UUID.class);
            verify(player).addResourcePack(packId.capture(), eq("http://play.example.com:8088/pack.zip"),
                isNull(), any(String.class), eq(false));

            listener.onResourcePackStatus(new PlayerResourcePackStatusEvent(player, packId.getValue(),
                PlayerResourcePackStatusEvent.Status.DECLINED));

            dialogs.verify(() -> PaperDialogHelper.releaseDeferred(player));
        }
    }
}
