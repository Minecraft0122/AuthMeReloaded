package fr.xephi.authme.message;

import ch.jalu.configme.resource.PropertyReader;
import ch.jalu.configme.resource.YamlFileReader;
import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import fr.xephi.authme.TestHelper;
import fr.xephi.authme.util.StringUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static fr.xephi.authme.message.MessagePathHelper.MESSAGES_FOLDER;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Checks that the entries in messages_xx.yml files have the {@link MessageKey#getTags() placeholders}
 * that are defined for the given message.
 */
class MessageFilePlaceholderTest {

    /** Defines exclusions: a (key, tag) pair in this map will not be checked in the test. */
    private static final Multimap<MessageKey, String> EXCLUSIONS = ImmutableMultimap.<MessageKey, String>builder()
        .put(MessageKey.INCORRECT_RECOVERY_CODE, "%count")
        .putAll(MessageKey.MAX_REGISTER_EXCEEDED, "%max_acc", "%reg_count", "%reg_names")
        .build();

    @ParameterizedTest(name = "{1}")
    @MethodSource("buildParams")
    void shouldHaveAllPlaceholders(File messagesFile, String messagesFilename) {
        // given
        PropertyReader reader = new YamlFileReader(messagesFile);
        List<String> errors = new ArrayList<>(0);

        // when
        for (MessageKey key : MessageKey.values()) {
            List<String> missingTags = findMissingTags(key, reader);
            if (!missingTags.isEmpty()) {
                errors.add("Message key '" + key + "' should have tags: " + String.join(", ", missingTags));
            }
        }

        // then
        if (!errors.isEmpty()) {
            fail("Errors while validating '" + messagesFilename + "':\n- " + String.join("\n- ", errors));
        }
    }

    @Test
    void shouldHaveEmailDialogTranslationsForEveryLocale() {
        File folder = TestHelper.getJarFile("/" + MESSAGES_FOLDER);
        File defaultFile = TestHelper.getJarFile("/messages/messages_en.yml");
        PropertyReader defaultReader = new YamlFileReader(defaultFile);
        List<String> keys = List.of(
            "dialog.email.title", "dialog.email.show", "dialog.email.add", "dialog.email.change",
            "dialog.email.recover", "dialog.email.code", "dialog.email.setpassword", "dialog.email.confirm",
            "dialog.email.email_field", "dialog.email.confirm_field", "dialog.email.current_field",
            "dialog.email.new_field", "dialog.email.code_field", "dialog.email.new_password_field",
            "dialog.email.submit");
        List<String> defaultValues = keys.stream().map(defaultReader::getString).collect(Collectors.toList());

        File[] files = folder.listFiles();
        if (files == null) {
            throw new IllegalStateException("Could not read folder '" + folder + "'");
        }
        for (File file : files) {
            if (!MessagePathHelper.isMessagesFile(file.getName())) {
                continue;
            }
            PropertyReader reader = new YamlFileReader(file);
            List<String> values = keys.stream().map(reader::getString).collect(Collectors.toList());
            assertFalse(values.stream().anyMatch(StringUtils::isBlank),
                "Email dialog translations should be complete in " + file.getName());
            if (!file.getName().equals("messages_en.yml")) {
                assertFalse(values.equals(defaultValues),
                    "Email dialog must not be an untranslated copy of English in " + file.getName());
            }
        }
    }

    private List<String> findMissingTags(MessageKey key, PropertyReader reader) {
        if (key.getTags().length > 0 && reader.contains(key.getKey())) {
            String message = reader.getString(key.getKey());
            return Arrays.stream(key.getTags())
                .filter(tag -> !EXCLUSIONS.get(key).contains(tag) && !message.contains(tag))
                .collect(Collectors.toList());
        }
        return Collections.emptyList();
    }

    static Stream<Arguments> buildParams() {
        File folder = TestHelper.getJarFile("/" + MESSAGES_FOLDER);

        File[] files = folder.listFiles();
        if (files == null) {
            throw new IllegalStateException("Could not read folder '" + folder + "'");
        }

        List<Arguments> messageFiles = Arrays.stream(files)
            .filter(file -> MessagePathHelper.isMessagesFile(file.getName()))
            .map(file -> Arguments.of(file, file.getName()))
            .collect(Collectors.toList());
        if (messageFiles.isEmpty()) {
            throw new IllegalStateException("Found zero messages files (is the folder correct?)");
        }
        return messageFiles.stream();
    }
}
