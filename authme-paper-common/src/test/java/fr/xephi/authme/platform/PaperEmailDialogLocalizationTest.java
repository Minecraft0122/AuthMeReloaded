package fr.xephi.authme.platform;

import fr.xephi.authme.AuthMe;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests that the email dialogs take all of their text from the translated {@link DialogMenuSpec} and
 * {@link DialogWindowSpec} instead of embedding user-facing labels.
 */
class PaperEmailDialogLocalizationTest {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    @Test
    void shouldCreateMenuButtonsFromTranslatedSpec() {
        // given
        Player player = mockPlayer();
        DialogMenuSpec menu = new DialogMenuSpec("Email",
            List.of(new DialogButtonSpec("Show Email", List.of("email", "show")),
                new DialogButtonSpec("Add Email", List.of("email", "add"))),
            "Cancel", true);
        List<String> labels = new ArrayList<>();
        try (var buttons = mockStatic(ActionButton.class);
             var actions = mockStatic(DialogAction.class)) {
            buttons.when(() -> ActionButton.builder(any(Component.class)))
                .thenAnswer(invocation -> {
                    labels.add(PLAIN.serialize(invocation.getArgument(0)));
                    return mock(ActionButton.Builder.class, RETURNS_SELF);
                });
            actions.when(() -> DialogAction.customClick(any(DialogActionCallback.class), any()))
                .thenReturn(null);

            // when
            List<ActionButton> created = PaperDialogHelper.createMenuButtons(player, menu, parts -> {
            });

            // then
            assertThat(created.size(), is(2));
            assertThat(labels, contains("Show Email", "Add Email"));
        }
    }

    @Test
    void shouldCreateSubmitButtonWithTranslatedLabel() {
        // given
        Player player = mockPlayer();
        DialogWindowSpec form = new DialogWindowSpec("Add Email",
            List.of(new DialogInputSpec("email", "Email", 254)),
            "Submit", "Cancel", true, true, null);
        List<String> labels = new ArrayList<>();
        try (var buttons = mockStatic(ActionButton.class);
             var actions = mockStatic(DialogAction.class)) {
            buttons.when(() -> ActionButton.builder(any(Component.class)))
                .thenAnswer(invocation -> {
                    labels.add(PLAIN.serialize(invocation.getArgument(0)));
                    return mock(ActionButton.Builder.class, RETURNS_SELF);
                });
            actions.when(() -> DialogAction.customClick(any(DialogActionCallback.class), any()))
                .thenReturn(null);

            // when
            PaperDialogHelper.createFormSubmitButton(player, form, List.of("email", "add"), parts -> {
            });

            // then
            assertThat(labels, contains("Submit"));
        }
    }

    @Test
    void shouldSubmitFormValuesAfterTheCommandPrefix() {
        // given
        Player player = mockPlayer();
        EntityScheduler scheduler = mock(EntityScheduler.class);
        when(player.getScheduler()).thenReturn(scheduler);
        AuthMe plugin = mock(AuthMe.class);
        DialogWindowSpec form = new DialogWindowSpec("Change Email",
            List.of(new DialogInputSpec("old", "Current email", 254),
                new DialogInputSpec("email", "New email", 254)),
            "Submit", "Cancel", true, true, null);
        DialogResponseView response = mock(DialogResponseView.class);
        when(response.getText("old")).thenReturn("old@example.com");
        when(response.getText("email")).thenReturn("name+tag@example.com");
        List<List<String>> submitted = new ArrayList<>();
        try (var buttons = mockStatic(ActionButton.class);
             var actions = mockStatic(DialogAction.class);
             var plugins = mockStatic(JavaPlugin.class)) {
            buttons.when(() -> ActionButton.builder(any(Component.class)))
                .thenReturn(mock(ActionButton.Builder.class, RETURNS_SELF));
            plugins.when(() -> JavaPlugin.getPlugin(AuthMe.class)).thenReturn(plugin);
            DialogActionCallback[] callback = new DialogActionCallback[1];
            actions.when(() -> DialogAction.customClick(any(DialogActionCallback.class), any()))
                .thenAnswer(invocation -> {
                    callback[0] = invocation.getArgument(0);
                    return null;
                });
            PaperDialogHelper.createFormSubmitButton(player, form, List.of("email", "change"),
                submitted::add);

            doAnswer(invocation -> {
                invocation.<Consumer<ScheduledTask>>getArgument(1).accept(null);
                return null;
            }).when(scheduler).run(eq(plugin), any(), any());

            // when
            callback[0].accept(response, player);

            // then
            verify(player).closeDialog();
            assertThat(submitted, contains(List.of("email", "change", "old@example.com",
                "name+tag@example.com")));
        } finally {
            PaperDialogHelper.clearPresentation(player);
        }
    }

    private static Player mockPlayer() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        return player;
    }
}