package fr.xephi.authme.service;

import fr.xephi.authme.mail.EmailService;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.message.Messages;
import fr.xephi.authme.permission.PermissionsManager;
import fr.xephi.authme.permission.PlayerPermission;
import fr.xephi.authme.platform.DialogButtonSpec;
import fr.xephi.authme.platform.DialogInputSpec;
import fr.xephi.authme.platform.DialogMenuSpec;
import fr.xephi.authme.platform.DialogWindowSpec;
import fr.xephi.authme.process.register.RegisterSecondaryArgument;
import fr.xephi.authme.process.register.RegistrationType;
import fr.xephi.authme.settings.properties.RegistrationSettings;
import org.bukkit.entity.Player;

import javax.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Builds translated dialog specs shared by all platform-specific dialog renderers.
 */
public class DialogWindowService {

    private static final int DEFAULT_MAX_INPUT_LENGTH = 100;
    private static final int TOTP_CODE_MAX_INPUT_LENGTH = 16;
    private static final int EMAIL_MAX_INPUT_LENGTH = 254;

    /** Email subcommands in the order the menu offers them. */
    private static final List<String> EMAIL_OPERATIONS =
        List.of("show", "add", "change", "recover", "code", "setpassword", "confirm");

    @Inject
    private CommonService commonService;

    @Inject
    private Messages messages;

    @Inject
    private EmailService emailService;

    @Inject
    private PermissionsManager permissionsManager;

    DialogWindowService() {
    }

    public DialogWindowSpec createLoginDialog(Player player) {
        boolean showRecovery = commonService.getProperty(RegistrationSettings.DIALOG_SHOW_FORGOT_PASSWORD_BUTTON)
            && emailService.hasAllInformation();
        boolean showBody = commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY);
        return createLoginDialogSpec(
            key -> getPostJoinMessage(player, key),
            showRecovery,
            false,
            false,
            showBody);
    }

    public DialogWindowSpec createPreJoinLoginDialog(String playerName) {
        boolean showRecovery = commonService.getProperty(RegistrationSettings.DIALOG_SHOW_FORGOT_PASSWORD_BUTTON)
            && emailService.hasAllInformation();
        boolean showBody = commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY);
        Function<MessageKey, String> text = key -> messages.retrieveSingle(playerName, key);

        // When recovery is shown it occupies the secondary button slot, so cancel button is suppressed.
        // Escape is also disabled: the player must either submit, use recovery, or disconnect.
        boolean showCancelButton = !showRecovery && commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_SHOW_CANCEL_BUTTON);
        boolean canCloseWithEscape = !showRecovery && commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_ALLOW_CLOSE_WITH_ESCAPE);

        // Password field only — email is collected on a separate recovery page if needed
        return new DialogWindowSpec(
            text.apply(MessageKey.DIALOG_LOGIN_TITLE),
            List.of(new DialogInputSpec("password", text.apply(MessageKey.DIALOG_LOGIN_PASSWORD), DEFAULT_MAX_INPUT_LENGTH)),
            text.apply(MessageKey.DIALOG_LOGIN_BUTTON),
            showRecovery ? text.apply(MessageKey.DIALOG_LOGIN_RECOVERY_BUTTON) : text.apply(MessageKey.DIALOG_CANCEL_BUTTON),
            showRecovery || showCancelButton,
            canCloseWithEscape,
            showRecovery ? "forgot_password" : null,
            showBody ? text.apply(MessageKey.DIALOG_LOGIN_BODY) : null,
            commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY));
    }

    public DialogWindowSpec createPreJoinRecoveryDialog(String playerName) {
        boolean showBody = commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY);
        Function<MessageKey, String> text = key -> messages.retrieveSingle(playerName, key);

        return new DialogWindowSpec(
            text.apply(MessageKey.DIALOG_RECOVERY_TITLE),
            List.of(new DialogInputSpec("email", text.apply(MessageKey.DIALOG_RECOVERY_EMAIL), DEFAULT_MAX_INPUT_LENGTH)),
            text.apply(MessageKey.DIALOG_RECOVERY_BUTTON),
            text.apply(MessageKey.DIALOG_CANCEL_BUTTON),
            true,
            false,
            null,
            showBody ? text.apply(MessageKey.DIALOG_RECOVERY_BODY) : null,
            commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY));
    }

    public DialogWindowSpec createTotpDialog(Player player) {
        boolean showBody = commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY);
        Function<MessageKey, String> text = key -> getPostJoinMessage(player, key);

        return new DialogWindowSpec(
            text.apply(MessageKey.DIALOG_TWO_FACTOR_TITLE),
            List.of(new DialogInputSpec("code",
                text.apply(MessageKey.DIALOG_TWO_FACTOR_CODE),
                TOTP_CODE_MAX_INPUT_LENGTH)),
            text.apply(MessageKey.DIALOG_TWO_FACTOR_BUTTON),
            text.apply(MessageKey.DIALOG_CANCEL_BUTTON),
            false,
            false,
            null,
            showBody ? text.apply(MessageKey.DIALOG_TWO_FACTOR_BODY) : null,
            commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY));
    }

    /**
     * Builds the email command menu listing every subcommand the player may run.
     *
     * @param player the player the menu is shown to
     * @return the menu spec, or null if the player may run none of the subcommands
     */
    public DialogMenuSpec createEmailMenuDialog(Player player) {
        List<DialogButtonSpec> buttons = new ArrayList<>();
        for (String operation : EMAIL_OPERATIONS) {
            if (permissionsManager.hasPermission(player, emailPermission(operation))) {
                buttons.add(new DialogButtonSpec(
                    getPostJoinMessage(player, emailLabelKey(operation)),
                    List.of("email", operation)));
            }
        }
        if (buttons.isEmpty()) {
            return null;
        }
        return new DialogMenuSpec(
            getPostJoinMessage(player, MessageKey.DIALOG_EMAIL_TITLE),
            buttons,
            getPostJoinMessage(player, MessageKey.DIALOG_CANCEL_BUTTON),
            true);
    }

    /**
     * Builds the email form for the given subcommand.
     *
     * @param player the player the form is shown to
     * @param operation the canonical email subcommand label (e.g. "add")
     * @return the form spec, or null if the subcommand has no form and is handled in chat
     */
    public DialogWindowSpec createEmailOperationDialog(Player player, String operation) {
        List<DialogInputSpec> inputs = createEmailInputs(operation,
            key -> getPostJoinMessage(player, key));
        if (inputs == null) {
            return null;
        }
        return new DialogWindowSpec(
            getPostJoinMessage(player, emailLabelKey(operation)),
            inputs,
            getPostJoinMessage(player, MessageKey.DIALOG_EMAIL_SUBMIT),
            getPostJoinMessage(player, MessageKey.DIALOG_CANCEL_BUTTON),
            true,
            true,
            null);
    }

    private static List<DialogInputSpec> createEmailInputs(String operation,
                                                           Function<MessageKey, String> textResolver) {
        return switch (operation) {
            case "add" -> List.of(
                new DialogInputSpec("email", textResolver.apply(MessageKey.DIALOG_EMAIL_EMAIL_FIELD),
                    EMAIL_MAX_INPUT_LENGTH),
                new DialogInputSpec("confirm", textResolver.apply(MessageKey.DIALOG_EMAIL_CONFIRM_FIELD),
                    EMAIL_MAX_INPUT_LENGTH));
            case "change" -> List.of(
                new DialogInputSpec("old", textResolver.apply(MessageKey.DIALOG_EMAIL_CURRENT_FIELD),
                    EMAIL_MAX_INPUT_LENGTH),
                new DialogInputSpec("email", textResolver.apply(MessageKey.DIALOG_EMAIL_NEW_FIELD),
                    EMAIL_MAX_INPUT_LENGTH));
            case "recover" -> List.of(
                new DialogInputSpec("email", textResolver.apply(MessageKey.DIALOG_EMAIL_EMAIL_FIELD),
                    EMAIL_MAX_INPUT_LENGTH));
            case "code", "confirm" -> List.of(
                new DialogInputSpec("code", textResolver.apply(MessageKey.DIALOG_EMAIL_CODE_FIELD),
                    DEFAULT_MAX_INPUT_LENGTH));
            case "setpassword" -> List.of(
                new DialogInputSpec("password", textResolver.apply(MessageKey.DIALOG_EMAIL_NEW_PASSWORD_FIELD),
                    DEFAULT_MAX_INPUT_LENGTH));
            default -> null;
        };
    }

    private static MessageKey emailLabelKey(String operation) {
        return switch (operation) {
            case "show" -> MessageKey.DIALOG_EMAIL_SHOW;
            case "add" -> MessageKey.DIALOG_EMAIL_ADD;
            case "change" -> MessageKey.DIALOG_EMAIL_CHANGE;
            case "recover" -> MessageKey.DIALOG_EMAIL_RECOVER;
            case "code" -> MessageKey.DIALOG_EMAIL_CODE;
            case "setpassword" -> MessageKey.DIALOG_EMAIL_SET_PASSWORD;
            case "confirm" -> MessageKey.DIALOG_EMAIL_CONFIRM;
            default -> MessageKey.DIALOG_EMAIL_TITLE;
        };
    }

    private static PlayerPermission emailPermission(String operation) {
        return switch (operation) {
            case "show" -> PlayerPermission.SEE_EMAIL;
            case "add" -> PlayerPermission.ADD_EMAIL;
            case "change" -> PlayerPermission.CHANGE_EMAIL;
            case "confirm" -> PlayerPermission.CONFIRM_EMAIL;
            default -> PlayerPermission.RECOVER_EMAIL;
        };
    }

    public DialogWindowSpec createRegisterDialog(Player player,
                                                 RegistrationType type,
                                                 RegisterSecondaryArgument secondArg) {
        return createRegisterDialogSpec(type, secondArg, key -> getPostJoinMessage(player, key), false, false);
    }

    public DialogWindowSpec createPreJoinRegisterDialog(String playerName,
                                                        RegistrationType type,
                                                        RegisterSecondaryArgument secondArg) {
        return createRegisterDialogSpec(type, secondArg, key -> messages.retrieveSingle(playerName, key),
            commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_SHOW_CANCEL_BUTTON),
            commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_ALLOW_CLOSE_WITH_ESCAPE));
    }

    private DialogWindowSpec createLoginDialogSpec(Function<MessageKey, String> textResolver,
                                                   boolean showRecovery,
                                                   boolean showCancelButton,
                                                   boolean canCloseWithEscape,
                                                   boolean showBody) {
        List<DialogInputSpec> inputs = new ArrayList<>();
        inputs.add(new DialogInputSpec("password",
            textResolver.apply(MessageKey.DIALOG_LOGIN_PASSWORD),
            DEFAULT_MAX_INPUT_LENGTH));
        if (showRecovery) {
            inputs.add(new DialogInputSpec("email",
                textResolver.apply(MessageKey.DIALOG_LOGIN_RECOVERY_EMAIL),
                DEFAULT_MAX_INPUT_LENGTH));
        }

        boolean showSecondaryButton = showRecovery || showCancelButton;
        String secondaryLabel = showRecovery
            ? textResolver.apply(MessageKey.DIALOG_LOGIN_RECOVERY_BUTTON)
            : textResolver.apply(MessageKey.DIALOG_CANCEL_BUTTON);

        return new DialogWindowSpec(
            textResolver.apply(MessageKey.DIALOG_LOGIN_TITLE),
            inputs,
            textResolver.apply(MessageKey.DIALOG_LOGIN_BUTTON),
            secondaryLabel,
            showSecondaryButton,
            canCloseWithEscape,
            showRecovery ? "email recover $(email)" : null,
            showBody ? textResolver.apply(MessageKey.DIALOG_LOGIN_BODY) : null,
            commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY));
    }

    private DialogWindowSpec createRegisterDialogSpec(RegistrationType type,
                                                      RegisterSecondaryArgument secondArg,
                                                      Function<MessageKey, String> textResolver,
                                                      boolean showSecondaryButton,
                                                      boolean canCloseWithEscape) {
        boolean showBody = commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY);
        List<DialogInputSpec> inputs = new ArrayList<>();

        if (type == RegistrationType.EMAIL) {
            inputs.add(new DialogInputSpec("email",
                textResolver.apply(MessageKey.DIALOG_REGISTER_EMAIL),
                DEFAULT_MAX_INPUT_LENGTH));
            if (secondArg == RegisterSecondaryArgument.CONFIRMATION) {
                inputs.add(new DialogInputSpec("confirm",
                    textResolver.apply(MessageKey.DIALOG_REGISTER_CONFIRM_EMAIL),
                    DEFAULT_MAX_INPUT_LENGTH));
            }
        } else {
            // For EMAIL_MANDATORY: email is placed before password — it is the account identifier
            // and mirrors the signup order most players expect (email → then choose a password).
            if (secondArg == RegisterSecondaryArgument.EMAIL_MANDATORY) {
                inputs.add(new DialogInputSpec("email",
                    textResolver.apply(MessageKey.DIALOG_REGISTER_EMAIL),
                    DEFAULT_MAX_INPUT_LENGTH));
            }
            inputs.add(new DialogInputSpec("password",
                textResolver.apply(MessageKey.DIALOG_REGISTER_PASSWORD),
                DEFAULT_MAX_INPUT_LENGTH));
            if (secondArg == RegisterSecondaryArgument.CONFIRMATION) {
                inputs.add(new DialogInputSpec("confirm",
                    textResolver.apply(MessageKey.DIALOG_REGISTER_CONFIRM_PASSWORD),
                    DEFAULT_MAX_INPUT_LENGTH));
            } else if (secondArg == RegisterSecondaryArgument.EMAIL_OPTIONAL) {
                inputs.add(new DialogInputSpec("email",
                    textResolver.apply(MessageKey.DIALOG_REGISTER_EMAIL),
                    DEFAULT_MAX_INPUT_LENGTH));
            }
        }

        return new DialogWindowSpec(
            textResolver.apply(MessageKey.DIALOG_REGISTER_TITLE),
            inputs,
            textResolver.apply(MessageKey.DIALOG_REGISTER_BUTTON),
            textResolver.apply(MessageKey.DIALOG_CANCEL_BUTTON),
            showSecondaryButton,
            canCloseWithEscape,
            null,
            showBody ? textResolver.apply(MessageKey.DIALOG_REGISTER_BODY) : null,
            commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY));
    }

    private String getPostJoinMessage(Player player, MessageKey key) {
        return commonService.retrieveSingleMessage(player, key);
    }
}
