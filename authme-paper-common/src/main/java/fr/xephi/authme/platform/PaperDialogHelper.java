package fr.xephi.authme.platform;

import fr.xephi.authme.AuthMe;
import fr.xephi.authme.process.register.RegisterSecondaryArgument;
import fr.xephi.authme.process.register.RegistrationType;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.time.Duration;

/**
 * Encapsulates the Paper-derived dialog API calls used by Paper and Folia.
 */
public final class PaperDialogHelper {

    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.legacySection();
    private static final Map<UUID, Runnable> OPEN_FORMS = new ConcurrentHashMap<>();
    private static final Map<UUID, Component> BACKGROUNDS = new ConcurrentHashMap<>();
    /** Dialog openers that wait for the cinematic resource pack to finish loading. */
    private static final Map<UUID, Deque<Runnable>> DEFERRED_FORMS = new ConcurrentHashMap<>();
    /** Players whose client is still downloading/reloading the cinematic resource pack. */
    private static final Set<UUID> PACK_PENDING = ConcurrentHashMap.newKeySet();
    private static BiFunction<CommandSender, List<String>, Boolean> commandExecutor;

    static void setCommandExecutor(BiFunction<CommandSender, List<String>, Boolean> executor) {
        commandExecutor = executor;
    }

    /** Render the loaded font inside the dialog; world HUD titles are hidden by dialog screens. */
    public static void setBackground(Player player, Component background) {
        BACKGROUNDS.put(player.getUniqueId(), background);
        Runnable refresh = OPEN_FORMS.get(player.getUniqueId());
        if (refresh != null) {
            refresh.run();
        }
    }

    public static void clearPresentation(Player player) {
        OPEN_FORMS.remove(player.getUniqueId());
        BACKGROUNDS.remove(player.getUniqueId());
        // The session ended (logged in, kicked or quit): pending dialogs must be dropped, not opened.
        DEFERRED_FORMS.remove(player.getUniqueId());
        PACK_PENDING.remove(player.getUniqueId());
    }

    /**
     * Marks that the client is about to reload resources for the cinematic pack, so dialogs are deferred.
     * The reload screen hides any dialog opened before it finishes.
     */
    public static void markPackPending(Player player) {
        PACK_PENDING.add(player.getUniqueId());
    }

    static boolean isPackPending(Player player) {
        return PACK_PENDING.contains(player.getUniqueId());
    }

    /** Returns whether the opener was deferred; the caller must not open the dialog itself in that case. */
    static boolean deferUntilPackLoaded(Player player, Runnable opener) {
        if (!PACK_PENDING.contains(player.getUniqueId())) {
            return false;
        }
        DEFERRED_FORMS.computeIfAbsent(player.getUniqueId(), key -> new ArrayDeque<>()).add(opener);
        return true;
    }

    /** Opens every dialog that waited for the pack; safe to call multiple times. */
    public static void releaseDeferred(Player player) {
        PACK_PENDING.remove(player.getUniqueId());
        Deque<Runnable> openers = DEFERRED_FORMS.remove(player.getUniqueId());
        if (openers == null || !player.isOnline()) {
            return;
        }
        openers.forEach(Runnable::run);
    }

    private PaperDialogHelper() {
    }

    static void closeDialog(Player player) {
        OPEN_FORMS.remove(player.getUniqueId());
        player.closeDialog();
    }

    static void showLoginDialog(Player player, DialogWindowSpec dialog) {
        showCommandDialog(player, dialog, "login $(password)");
    }

    static void showTotpDialog(Player player, DialogWindowSpec dialog) {
        showCommandDialog(player, dialog, "2fa code $(code)");
    }

    static void showRegisterDialog(Player player, RegistrationType type, RegisterSecondaryArgument secondArg,
                                   DialogWindowSpec dialog) {
        showCommandDialog(player, dialog, createRegisterTemplate(type, secondArg));
    }

    public static Dialog createPreJoinLoginDialog(DialogWindowSpec dialog) {
        DialogBase base = createPreJoinBase(dialog, dialog.canCloseWithEscape());

        ActionButton loginButton = ActionButton.builder(legacyComponent(dialog.primaryButtonLabel()))
            .action(DialogAction.customClick(PaperDialogActionKeys.PRE_JOIN_LOGIN_SUBMIT, null))
            .build();

        // Recovery button if the spec includes a secondary command, otherwise a plain cancel button
        Key secondaryKey = dialog.secondaryButtonCommand() != null
            ? PaperDialogActionKeys.PRE_JOIN_LOGIN_RECOVERY
            : PaperDialogActionKeys.PRE_JOIN_LOGIN_CANCEL;

        return Dialog.create(factory -> factory.empty()
            .base(base)
            .type(createButtonDialogType(dialog, createPreJoinButtons(dialog, loginButton, secondaryKey))));
    }

    public static Dialog createPreJoinRecoveryDialog(DialogWindowSpec dialog) {
        DialogBase base = createPreJoinBase(dialog, false);

        ActionButton submitButton = ActionButton.builder(legacyComponent(dialog.primaryButtonLabel()))
            .action(DialogAction.customClick(PaperDialogActionKeys.PRE_JOIN_RECOVERY_SUBMIT, null))
            .build();

        return Dialog.create(factory -> factory.empty()
            .base(base)
            .type(createButtonDialogType(dialog, createPreJoinButtons(dialog, submitButton,
                PaperDialogActionKeys.PRE_JOIN_RECOVERY_CANCEL))));
    }

    public static Dialog createPreJoinRegisterDialog(DialogWindowSpec dialog) {
        DialogBase base = createPreJoinBase(dialog, dialog.canCloseWithEscape());

        ActionButton registerButton = ActionButton.builder(legacyComponent(dialog.primaryButtonLabel()))
            .action(DialogAction.customClick(PaperDialogActionKeys.PRE_JOIN_REGISTER_SUBMIT, null))
            .build();

        return Dialog.create(factory -> factory.empty()
            .base(base)
            .type(createButtonDialogType(dialog, createPreJoinButtons(dialog,
                registerButton,
                PaperDialogActionKeys.PRE_JOIN_REGISTER_CANCEL))));
    }

    static DialogBase createPreJoinBase(DialogWindowSpec dialog, boolean allowEscape) {
        return DialogBase.builder(legacyComponent(dialog.title()))
            .inputs(createInputs(dialog))
            .body(createBody(dialog))
            .canCloseWithEscape(allowEscape)
            .afterAction(DialogBase.DialogAfterAction.CLOSE)
            .build();
    }

    private static void showCommandDialog(Player player, DialogWindowSpec dialog, String commandTemplate) {
        if (deferUntilPackLoaded(player, () -> renderCommandDialog(player, dialog, commandTemplate))) {
            return;
        }
        renderCommandDialog(player, dialog, commandTemplate);
    }

    private static void renderCommandDialog(Player player, DialogWindowSpec dialog, String commandTemplate) {
        Runnable render = () -> player.showDialog(createInGameCommandDialog(player, dialog, commandTemplate));
        OPEN_FORMS.put(player.getUniqueId(), render);
        render.run();
    }

    private static Dialog createInGameCommandDialog(Player player, DialogWindowSpec dialog, String commandTemplate) {
        Component title = legacyComponent(dialog.title());
        Component background = BACKGROUNDS.get(player.getUniqueId());
        if (background != null) {
            // Header text is outside the scrolling body's scissor. A zero-advance background
            // paints behind the controls without consuming their layout height or clipping the image.
            Component rewind = Component.text("\uE102").font(background.style().font());
            title = Component.empty().append(rewind).append(background).append(rewind).append(title);
        }
        DialogBase base = DialogBase.builder(title)
            .inputs(createInputs(dialog))
            .body(createBody(dialog))
            .canCloseWithEscape(dialog.canCloseWithEscape())
            .afterAction(DialogBase.DialogAfterAction.CLOSE)
            .build();

        ActionButton primaryButton = ActionButton.builder(legacyComponent(dialog.primaryButtonLabel()))
            .action(commandAction(player, commandTemplate))
            .build();

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(primaryButton);
        if (dialog.showSecondaryButton() && dialog.secondaryButtonCommand() != null) {
            buttons.add(ActionButton.builder(legacyComponent(dialog.secondaryButtonLabel()))
                .action(commandAction(player, dialog.secondaryButtonCommand()))
                .build());
        }

        return Dialog.create(factory -> factory.empty()
            .base(base)
            .type(createButtonDialogType(dialog, buttons)));
    }

    private static DialogAction commandAction(Player player, String template) {
        return submitAction(player, response -> {
            List<String> parts = new ArrayList<>();
            for (String token : template.split(" ")) {
                String value = token.startsWith("$(") && token.endsWith(")")
                    ? response.getText(token.substring(2, token.length() - 1)) : token;
                parts.add(value == null ? "" : value);
            }
            return () -> commandExecutor.apply(player, parts);
        });
    }

    private static DialogAction submitAction(Player player,
            java.util.function.Function<io.papermc.paper.dialog.DialogResponseView, Runnable> submission) {
        return DialogAction.customClick((response, audience) -> {
            if (audience != player || response == null) {
                return;
            }
            Runnable action = submission.apply(response);
            player.getScheduler().run(JavaPlugin.getPlugin(AuthMe.class), task -> {
                closeDialog(player);
                action.run();
            }, null);
        }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build());
    }

    static boolean showEmailMenu(Player player, DialogMenuSpec menu, Consumer<List<String>> submit) {
        OPEN_FORMS.remove(player.getUniqueId());
        List<ActionButton> buttons = createMenuButtons(player, menu, submit);
        if (menu.cancelButtonLabel() != null) {
            buttons.add(ActionButton.builder(legacyComponent(menu.cancelButtonLabel())).build());
        }
        player.showDialog(Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(legacyComponent(menu.title()))
                .canCloseWithEscape(menu.canCloseWithEscape())
                .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
            .type(DialogType.multiAction(buttons).columns(2).build())));
        return true;
    }

    /** Creates one button per menu entry; the labels come from the translated {@link DialogMenuSpec}. */
    static List<ActionButton> createMenuButtons(Player player, DialogMenuSpec menu, Consumer<List<String>> submit) {
        List<ActionButton> buttons = new ArrayList<>();
        for (DialogButtonSpec button : menu.buttons()) {
            buttons.add(ActionButton.builder(legacyComponent(button.label()))
                .action(submitAction(player, response -> () -> submit.accept(button.command())))
                .build());
        }
        return buttons;
    }

    static boolean showEmailDialog(Player player, DialogWindowSpec spec, List<String> commandPrefix,
                                   Consumer<List<String>> submit) {
        OPEN_FORMS.remove(player.getUniqueId());
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(createFormSubmitButton(player, spec, commandPrefix, submit));
        if (spec.showSecondaryButton()) {
            buttons.add(ActionButton.builder(legacyComponent(spec.secondaryButtonLabel())).build());
        }
        player.showDialog(Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(legacyComponent(spec.title())).inputs(createInputs(spec))
                .canCloseWithEscape(spec.canCloseWithEscape())
                .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
            .type(DialogType.multiAction(buttons).columns(spec.buttonColumns()).build())));
        return true;
    }

    /** Creates the submit button that appends the form's field values to the given command prefix. */
    static ActionButton createFormSubmitButton(Player player, DialogWindowSpec spec, List<String> commandPrefix,
                                               Consumer<List<String>> submit) {
        List<DialogInputSpec> inputs = spec.inputs();
        return ActionButton.builder(legacyComponent(spec.primaryButtonLabel()))
            .action(submitAction(player, response -> {
                List<String> parts = new ArrayList<>(commandPrefix);
                for (DialogInputSpec input : inputs) {
                    String value = response.getText(input.id());
                    parts.add(value == null ? "" : value);
                }
                return () -> submit.accept(parts);
            })).build();
    }

    private static DialogType createButtonDialogType(DialogWindowSpec dialog, List<ActionButton> buttons) {
        return DialogType.multiAction(buttons).columns(dialog.buttonColumns()).build();
    }

    private static List<ActionButton> createPreJoinButtons(DialogWindowSpec dialog,
                                                           ActionButton primaryButton,
                                                           net.kyori.adventure.key.Key cancelActionKey) {
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(primaryButton);
        if (dialog.showSecondaryButton()) {
            buttons.add(ActionButton.builder(legacyComponent(dialog.secondaryButtonLabel()))
                .action(DialogAction.customClick(cancelActionKey, null))
                .build());
        }
        return buttons;
    }

    private static List<DialogInput> createInputs(DialogWindowSpec dialog) {
        List<DialogInput> inputs = new ArrayList<>();
        for (DialogInputSpec input : dialog.inputs()) {
            inputs.add(DialogInput.text(input.id(), legacyComponent(input.label()))
                .maxLength(input.maxLength())
                .build());
        }
        return inputs;
    }

    private static List<DialogBody> createBody(DialogWindowSpec dialog) {
        if (dialog.body() == null) {
            return List.of();
        }
        return List.of(DialogBody.plainMessage(legacyComponent(dialog.body())));
    }

    private static String createRegisterTemplate(RegistrationType type, RegisterSecondaryArgument secondArg) {
        if (type == RegistrationType.EMAIL) {
            if (secondArg == RegisterSecondaryArgument.CONFIRMATION) {
                return "register $(email) $(confirm)";
            }
            return "register $(email)";
        }

        if (secondArg == RegisterSecondaryArgument.CONFIRMATION) {
            return "register $(password) $(confirm)";
        }
        if (secondArg == RegisterSecondaryArgument.EMAIL_MANDATORY
            || secondArg == RegisterSecondaryArgument.EMAIL_OPTIONAL) {
            return "register $(password) $(email)";
        }
        return "register $(password)";
    }

    private static Component legacyComponent(String text) {
        return LEGACY_SERIALIZER.deserialize(text);
    }
}
