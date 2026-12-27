package fr.xephi.authme.platform;

import java.util.List;
import java.util.Objects;

/**
 * Resolved text for a dialog offering several independent actions, such as the email command menu.
 *
 * @param title the dialog title
 * @param buttons the action buttons, each submitting its own command
 * @param cancelButtonLabel label of a button that only dismisses the dialog (null = no such button)
 * @param canCloseWithEscape whether the dialog may be dismissed with escape when the platform supports it
 */
public record DialogMenuSpec(String title,
                             List<DialogButtonSpec> buttons,
                             String cancelButtonLabel,
                             boolean canCloseWithEscape) {

    public DialogMenuSpec {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(buttons, "buttons");
        buttons = List.copyOf(buttons);
    }
}
