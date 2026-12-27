package fr.xephi.authme.platform;

import java.util.List;
import java.util.Objects;

/**
 * One action button of a {@link DialogMenuSpec}: a translated label and the command it submits.
 *
 * @param label the translated button label
 * @param command the command parts submitted when the button is clicked
 */
public record DialogButtonSpec(String label, List<String> command) {

    public DialogButtonSpec {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(command, "command");
        command = List.copyOf(command);
    }
}
