package fr.xephi.authme.platform;

import fr.xephi.authme.process.register.RegisterSecondaryArgument;
import fr.xephi.authme.process.register.RegistrationType;
import org.bukkit.entity.Player;
import java.util.List;
import java.util.function.Consumer;

/**
 * Platform adapter for showing graphical dialog UIs to players on supported platforms (1.21.6+).
 * The default implementation is a no-op (dialog not supported).
 */
public interface DialogAdapter {

    /**
     * Opens an email form. The submitted parts are the given command prefix followed by the field values,
     * in the order of {@link DialogWindowSpec#inputs()}.
     *
     * @param player the player to show the form to
     * @param dialog the resolved form text and inputs
     * @param commandPrefix the command parts the field values are appended to
     * @param submit receives the combined command parts
     * @return true if the form was shown
     */
    default boolean showEmailDialog(Player player, DialogWindowSpec dialog, List<String> commandPrefix,
                                    Consumer<List<String>> submit) {
        return false;
    }

    /**
     * Opens the email command menu. Each button submits the command defined by its {@link DialogButtonSpec}.
     *
     * @param player the player to show the menu to
     * @param menu the resolved menu text and buttons
     * @param submit receives the command parts of the clicked button
     * @return true if the menu was shown
     */
    default boolean showEmailMenu(Player player, DialogMenuSpec menu, Consumer<List<String>> submit) {
        return false;
    }

    /**
     * Returns whether this platform supports showing dialog UIs.
     *
     * @return true if dialog UI is supported, false otherwise
     */
    default boolean isDialogSupported() {
        return false;
    }

    /** Returns whether both the platform and this player's client support dialogs. */
    default boolean isDialogSupported(Player player) {
        return isDialogSupported();
    }

    /**
     * Shows the login dialog to the given player.
     *
     * @param player the player to show the dialog to
     * @param dialog the resolved dialog text and UX options
     */
    default void showLoginDialog(Player player, DialogWindowSpec dialog) {
    }

    /**
     * Shows the two-factor authentication dialog to the given player.
     *
     * @param player the player to show the dialog to
     * @param dialog the resolved dialog text and UX options
     */
    default void showTotpDialog(Player player, DialogWindowSpec dialog) {
    }

    /**
     * Shows the register dialog to the given player.
     *
     * @param player the player to show the dialog to
     * @param type the registration type (password or email)
     * @param secondArg the secondary argument type for registration
     * @param dialog the resolved dialog text and UX options
     */
    default void showRegisterDialog(Player player, RegistrationType type,
                                    RegisterSecondaryArgument secondArg, DialogWindowSpec dialog) {
    }

    /**
     * Closes any open dialog for the given player (e.g. after a force-login via the API).
     * Has no effect if no dialog is currently open or if dialogs are not supported on this platform.
     *
     * @param player the player whose dialog should be closed
     */
    default void closeDialog(Player player) {
    }
}
