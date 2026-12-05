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
import java.util.List;
import java.util.Map;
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

    static boolean showEmailDialog(Player player, String operation, Consumer<List<String>> submit) {
        OPEN_FORMS.remove(player.getUniqueId());
        if (operation.isEmpty()) {
            List<ActionButton> buttons = new ArrayList<>();
            for (String name : List.of("show", "add", "change", "recover", "code", "setpassword", "confirm")) {
                if (!player.hasPermission(emailPermission(name))) {
                    continue;
                }
                buttons.add(ActionButton.builder(Component.text(emailLabel(name)))
                    .action(submitAction(player, response -> () -> submit.accept(List.of("email", name))))
                    .build());
            }
            buttons.add(ActionButton.builder(Component.text("取消 / Cancel")).build());
            player.showDialog(Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("邮箱管理 / Email"))
                    .canCloseWithEscape(true).afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.multiAction(buttons).columns(2).build())));
            return true;
        }
        List<DialogInputSpec> inputs = switch (operation) {
            case "add" -> List.of(new DialogInputSpec("email", "邮箱地址 / Email", 254),
                new DialogInputSpec("confirm", "再次输入邮箱 / Confirm email", 254));
            case "change" -> List.of(new DialogInputSpec("old", "原邮箱 / Current email", 254),
                new DialogInputSpec("email", "新邮箱 / New email", 254));
            case "recover" -> List.of(new DialogInputSpec("email", "邮箱地址 / Email", 254));
            case "code", "confirm" -> List.of(new DialogInputSpec("code", "验证码 / Code", 100));
            case "setpassword" -> List.of(new DialogInputSpec("password", "新密码 / New password", 100));
            default -> null;
        };
        if (inputs == null) {
            return false;
        }
        DialogWindowSpec spec = new DialogWindowSpec(emailLabel(operation), inputs, "提交 / Submit",
            "取消 / Cancel", true, true, null);
        ActionButton button = ActionButton.builder(Component.text(spec.primaryButtonLabel()))
            .action(submitAction(player, response -> {
                List<String> parts = new ArrayList<>(List.of("email", operation));
                for (DialogInputSpec input : inputs) {
                    String value = response.getText(input.id());
                    parts.add(value == null ? "" : value);
                }
                return () -> submit.accept(parts);
            })).build();
        player.showDialog(Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text(spec.title())).inputs(createInputs(spec))
                .canCloseWithEscape(true).afterAction(DialogBase.DialogAfterAction.CLOSE).build())
            .type(DialogType.multiAction(List.of(button,
                ActionButton.builder(Component.text(spec.secondaryButtonLabel())).build())).columns(2).build())));
        return true;
    }

    private static String emailPermission(String operation) {
        return "authme.player.email." + switch (operation) {
            case "show" -> "see";
            case "code", "setpassword" -> "recover";
            default -> operation;
        };
    }

    private static String emailLabel(String operation) {
        return switch (operation) {
            case "show" -> "查看邮箱 / Show email";
            case "add" -> "绑定邮箱 / Add email";
            case "change" -> "更换邮箱 / Change email";
            case "recover" -> "找回密码 / Recover password";
            case "code" -> "找回验证码 / Recovery code";
            case "setpassword" -> "设置新密码 / Set password";
            case "confirm" -> "验证邮箱 / Confirm email";
            default -> "邮箱 / Email";
        };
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
