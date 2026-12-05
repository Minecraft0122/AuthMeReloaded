package fr.xephi.authme.platform;

import fr.xephi.authme.AuthMe;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PaperDialogSubmissionTest {
    @Test
    void configurationFormsCloseInsteadOfOpeningTheWaitingForResponseScreen() {
        DialogBase.Builder base = mock(DialogBase.Builder.class, RETURNS_SELF);
        when(base.build()).thenReturn(mock(DialogBase.class));
        try (var bases = mockStatic(DialogBase.class)) {
            bases.when(() -> DialogBase.builder(any())).thenReturn(base);
            DialogWindowSpec spec = new DialogWindowSpec("Login", List.of(), "Submit", "Cancel",
                true, false, null);

            PaperDialogHelper.createPreJoinBase(spec, false);

            verify(base).afterAction(DialogBase.DialogAfterAction.CLOSE);
            verify(base, never()).afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void closesBeforeSubmittingLiteralEmailValuesOnThePlayerScheduler() throws Exception {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        EntityScheduler scheduler = mock(EntityScheduler.class);
        when(player.getScheduler()).thenReturn(scheduler);
        AuthMe plugin = mock(AuthMe.class);
        BiFunction<org.bukkit.command.CommandSender, List<String>, Boolean> executor = mock(BiFunction.class);
        PaperDialogHelper.setCommandExecutor(executor);
        DialogResponseView response = mock(DialogResponseView.class);
        when(response.getText("email")).thenReturn("name+tag@example.com");
        when(response.getText("confirm")).thenReturn("name+tag@example.com");
        try (var actions = mockStatic(DialogAction.class); var plugins = mockStatic(JavaPlugin.class)) {
            plugins.when(() -> JavaPlugin.getPlugin(AuthMe.class)).thenReturn(plugin);
            DialogActionCallback[] callback = new DialogActionCallback[1];
            actions.when(() -> DialogAction.customClick(any(DialogActionCallback.class), any()))
                .thenAnswer(invocation -> { callback[0] = invocation.getArgument(0); return null; });
            Method method = PaperDialogHelper.class.getDeclaredMethod("commandAction", Player.class, String.class);
            method.setAccessible(true);
            method.invoke(null, player, "email add $(email) $(confirm)");

            doAnswer(invocation -> {
                invocation.<Consumer<ScheduledTask>>getArgument(1).accept(null);
                return null;
            }).when(scheduler).run(eq(plugin), any(), any());
            callback[0].accept(response, player);

            var order = inOrder(player, executor);
            order.verify(player).closeDialog();
            order.verify(executor).apply(player,
                List.of("email", "add", "name+tag@example.com", "name+tag@example.com"));
        } finally {
            PaperDialogHelper.clearPresentation(player);
            PaperDialogHelper.setCommandExecutor(null);
        }
    }
}
