package fr.xephi.authme.command;

import ch.jalu.injector.factory.Factory;
import com.google.common.collect.Sets;
import fr.xephi.authme.command.TestCommandsUtil.TestLoginCommand;
import fr.xephi.authme.command.TestCommandsUtil.TestRegisterCommand;
import fr.xephi.authme.command.TestCommandsUtil.TestUnregisterCommand;
import fr.xephi.authme.command.help.HelpProvider;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.message.Messages;
import fr.xephi.authme.permission.PermissionsManager;
import fr.xephi.authme.platform.DialogAdapter;
import fr.xephi.authme.platform.DialogButtonSpec;
import fr.xephi.authme.platform.DialogInputSpec;
import fr.xephi.authme.platform.DialogMenuSpec;
import fr.xephi.authme.platform.DialogWindowSpec;
import fr.xephi.authme.service.DialogWindowService;
import fr.xephi.authme.command.executable.email.EmailBaseCommand;
import org.bukkit.entity.Player;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static fr.xephi.authme.command.FoundResultStatus.INCORRECT_ARGUMENTS;
import static fr.xephi.authme.command.FoundResultStatus.MISSING_BASE_COMMAND;
import static fr.xephi.authme.command.FoundResultStatus.NO_PERMISSION;
import static fr.xephi.authme.command.FoundResultStatus.SUCCESS;
import static fr.xephi.authme.command.FoundResultStatus.UNKNOWN_LABEL;
import static java.util.Arrays.asList;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Test for {@link CommandHandler}.
 */
// Justification: It's more readable to use asList() everywhere in the test when we often generated two lists where one
// often consists of only one element, e.g. myMethod(asList("authme"), asList("my", "args"), ...)
@SuppressWarnings("ArraysAsListWithZeroOrOneArgument")
@ExtendWith(MockitoExtension.class)
class CommandHandlerTest {

    @Test
    void shouldOpenEmailMenuForBareEmailCommand() {
        Player player = mock(Player.class);
        CommandDescription description = mock(CommandDescription.class);
        DialogMenuSpec menu = new DialogMenuSpec("Email",
            List.of(new DialogButtonSpec("Show Email", List.of("email", "show"))), "Cancel", true);
        doReturn(EmailBaseCommand.class).when(description).getExecutableCommand();
        given(commandMapper.mapPartsToCommand(player, List.of("email")))
            .willReturn(new FoundCommandResult(description, List.of("email"), List.of(), 0, SUCCESS));
        given(dialogAdapter.isDialogSupported(player)).willReturn(true);
        given(dialogWindowService.createEmailMenuDialog(player)).willReturn(menu);
        given(dialogAdapter.showEmailMenu(eq(player), eq(menu), any())).willReturn(true);

        handler.processCommand(player, List.of("email"));

        verify(dialogAdapter).showEmailMenu(eq(player), eq(menu), any());
        verify(dialogAdapter, never()).showEmailDialog(any(), any(), any(), any());
        verifyNoHelp();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldSubmitEmailFormWithoutReparsingAtSignOrOtherCharacters() {
        Player player = mock(Player.class);
        CommandDescription description = mock(CommandDescription.class);
        given(description.getLabels()).willReturn(List.of("add", "addemail"));
        given(permissionsManager.hasPermission(player, null)).willReturn(true);
        given(dialogAdapter.isDialogSupported(player)).willReturn(true);
        DialogWindowSpec form = new DialogWindowSpec("Add Email",
            List.of(new DialogInputSpec("email", "Email", 254),
                new DialogInputSpec("confirm", "Confirm Email", 254)),
            "Submit", "Cancel", true, true, null);
        given(dialogWindowService.createEmailOperationDialog(player, "add")).willReturn(form);
        given(dialogAdapter.showEmailDialog(eq(player), eq(form), eq(List.of("email", "add")), any()))
            .willReturn(true);
        given(commandMapper.mapPartsToCommand(player, List.of("email", "addemail")))
            .willReturn(new FoundCommandResult(description, List.of("email", "addemail"), List.of(),
                0, INCORRECT_ARGUMENTS));
        handler.processCommand(player, List.of("email", "addemail"));
        ArgumentCaptor<Consumer<List<String>>> callback = ArgumentCaptor.forClass(Consumer.class);
        verify(dialogAdapter).showEmailDialog(eq(player), eq(form), eq(List.of("email", "add")),
            callback.capture());
        String email = "a+b@example.com";
        List<String> submitted = List.of("email", "add", email, email);
        doReturn(TestLoginCommand.class).when(description).getExecutableCommand();
        given(commandMapper.mapPartsToCommand(player, submitted))
            .willReturn(new FoundCommandResult(description, List.of("email", "add"), List.of(email, email),
                0, SUCCESS));

        callback.getValue().accept(submitted);

        verify(commandMapper).mapPartsToCommand(player, submitted);
        verify(mockedCommands.get(TestLoginCommand.class)).executeCommand(player, List.of(email, email));
    }

    @Test
    void shouldNotOpenEmailFormWithoutPermission() {
        Player player = mock(Player.class);
        CommandDescription description = mock(CommandDescription.class);
        given(commandMapper.mapPartsToCommand(player, List.of("email", "change")))
            .willReturn(new FoundCommandResult(description, List.of("email", "change"), List.of(),
                0, INCORRECT_ARGUMENTS));

        handler.processCommand(player, List.of("email", "change"));

        verify(messages).send(player, MessageKey.NO_PERMISSION);
        verify(dialogAdapter, never()).showEmailMenu(any(), any(), any());
        verify(dialogAdapter, never()).showEmailDialog(any(), any(), any(), any());
    }

    private void verifyNoHelp() {
        verify(helpProvider, never()).outputHelp(any(), any(), anyInt());
    }

    private CommandHandler handler;

    @Mock
    private Factory<ExecutableCommand> commandFactory;
    @Mock
    private CommandMapper commandMapper;
    @Mock
    private PermissionsManager permissionsManager;
    @Mock
    private Messages messages;
    @Mock
    private HelpProvider helpProvider;
    @Mock
    private DialogAdapter dialogAdapter;
    @Mock
    private DialogWindowService dialogWindowService;

    private Map<Class<? extends ExecutableCommand>, ExecutableCommand> mockedCommands = new HashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void initializeCommandMapper() {
        given(commandMapper.getCommandClasses()).willReturn(Sets.newHashSet(
            ExecutableCommand.class, TestLoginCommand.class, TestRegisterCommand.class, TestUnregisterCommand.class));
        setInjectorToMockExecutableCommandClasses();

        handler = new CommandHandler(commandFactory, commandMapper, permissionsManager, messages, helpProvider,
            dialogAdapter, dialogWindowService);
    }

    /**
     * Makes the injector return a mock when {@link ch.jalu.injector.Injector#newInstance(Class)} is invoked
     * with (a child of) ExecutableCommand.class. The mocks the injector creates are stored in {@link #mockedCommands}.
     * <p>
     * The {@link CommandMapper} is mocked in {@link #initializeCommandMapper()} to return certain test classes.
     */
    @SuppressWarnings("unchecked")
    private void setInjectorToMockExecutableCommandClasses() {
        given(commandFactory.newInstance(any(Class.class))).willAnswer(new Answer<Object>() {
            @Override
            public Object answer(InvocationOnMock invocation) throws Throwable {
                Class<?> clazz = invocation.getArgument(0);
                if (ExecutableCommand.class.isAssignableFrom(clazz)) {
                    Class<? extends ExecutableCommand> commandClass = (Class<? extends ExecutableCommand>) clazz;
                    ExecutableCommand mock = mock(commandClass);
                    mockedCommands.put(commandClass, mock);
                    return mock;
                }
                throw new IllegalStateException("Unexpected class '" + clazz.getName()
                    + "': Not a child of ExecutableCommand");
            }
        });
    }


    @Test
    void shouldCallMappedCommandWithArgs() {
        // given
        String bukkitLabel = "Authme";
        String[] bukkitArgs = {"Login", "myPass"};

        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        doReturn(TestLoginCommand.class).when(command).getExecutableCommand();
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList()))
            .willReturn(new FoundCommandResult(command, asList("Authme", "Login"), asList("myPass"), 0.0, SUCCESS));

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        ExecutableCommand executableCommand = mockedCommands.get(TestLoginCommand.class);
        verify(commandMapper).mapPartsToCommand(sender, asList("Authme", "Login", "myPass"));
        verify(executableCommand).executeCommand(sender, asList("myPass"));
        // Ensure that no error message was issued to the command sender
        verify(sender, never()).sendMessage(anyString());
    }

    @Test
    void shouldCallMappedCommandWithPreSplitParts() {
        // given
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        doReturn(TestLoginCommand.class).when(command).getExecutableCommand();
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList()))
            .willReturn(new FoundCommandResult(command, asList("Authme", "Login"), asList("myPass"), 0.0, SUCCESS));

        // when
        handler.processCommand(sender, asList("Authme", "Login", "myPass"));

        // then
        ExecutableCommand executableCommand = mockedCommands.get(TestLoginCommand.class);
        verify(commandMapper).mapPartsToCommand(sender, asList("Authme", "Login", "myPass"));
        verify(executableCommand).executeCommand(sender, asList("myPass"));
        verify(sender, never()).sendMessage(anyString());
    }

    @Test
    void shouldNotCallExecutableCommandIfNoPermission() {
        // given
        String bukkitLabel = "unreg";
        String[] bukkitArgs = {"testPlayer"};
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList()))
            .willReturn(new FoundCommandResult(command, asList("unreg"), asList("testPlayer"), 0.0, NO_PERMISSION));

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        verify(commandMapper).mapPartsToCommand(sender, asList("unreg", "testPlayer"));
        verify(command, never()).getExecutableCommand();
        verify(messages).send(sender, MessageKey.NO_PERMISSION);
    }

    @Test
    void shouldNotCallExecutableForWrongArguments() {
        // given
        String bukkitLabel = "unreg";
        String[] bukkitArgs = {"testPlayer"};
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        given(command.getExecutableCommand()).willReturn((Class) TestUnregisterCommand.class);
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList())).willReturn(
            new FoundCommandResult(command, asList("unreg"), asList("testPlayer"), 0.0, INCORRECT_ARGUMENTS));
        given(permissionsManager.hasPermission(sender, command.getPermission())).willReturn(true);

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        verify(commandMapper).mapPartsToCommand(sender, asList("unreg", "testPlayer"));
        verify(messages).send(sender, MessageKey.COMMAND_INCORRECT_ARGUMENTS);
        verify(helpProvider).outputHelp(eq(sender), any(FoundCommandResult.class), eq(HelpProvider.SHOW_ARGUMENTS));
        verify(messages).send(eq(sender), eq(MessageKey.COMMAND_DETAILED_HELP), anyString());
        verify(sender, never()).sendMessage(anyString());
    }

    @Test
    void shouldUseCustomMessageUponArgumentMismatch() {
        // given
        String bukkitLabel = "unreg";
        String[] bukkitArgs = {"testPlayer"};
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        given(command.getExecutableCommand()).willReturn((Class) TestUnregisterCommand.class);
        given(mockedCommands.get(TestUnregisterCommand.class).getArgumentsMismatchMessage())
            .willReturn(MessageKey.USAGE_RECOVER_EMAIL);
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList())).willReturn(
            new FoundCommandResult(command, asList("unreg"), asList("testPlayer"), 0.0, INCORRECT_ARGUMENTS));
        given(permissionsManager.hasPermission(sender, command.getPermission())).willReturn(true);

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        verify(commandMapper).mapPartsToCommand(sender, asList("unreg", "testPlayer"));
        verify(messages).send(sender, MessageKey.USAGE_RECOVER_EMAIL);
        verify(sender, never()).sendMessage(anyString());
    }

    @Test
    void shouldNotCallExecutableForWrongArgumentsAndPermissionDenied() {
        // given
        String bukkitLabel = "unreg";
        String[] bukkitArgs = {"testPlayer"};
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList())).willReturn(
            new FoundCommandResult(command, asList("unreg"), asList("testPlayer"), 0.0, INCORRECT_ARGUMENTS));
        given(permissionsManager.hasPermission(sender, command.getPermission())).willReturn(false);

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        verify(commandMapper).mapPartsToCommand(sender, asList("unreg", "testPlayer"));
        verify(command, never()).getExecutableCommand();
        verify(messages).send(sender, MessageKey.NO_PERMISSION);
    }

    @Test
    void shouldNotCallExecutableForFailedParsing() {
        // given
        String bukkitLabel = "unreg";
        String[] bukkitArgs = {"testPlayer"};
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList())).willReturn(
            new FoundCommandResult(command, asList("unreg"), asList("testPlayer"), 0.0, MISSING_BASE_COMMAND));

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        verify(commandMapper).mapPartsToCommand(sender, asList("unreg", "testPlayer"));
        verify(command, never()).getExecutableCommand();
        verify(messages).send(sender, MessageKey.COMMAND_FAILED_TO_PARSE);
        verify(sender, never()).sendMessage(anyString());
    }

    @Test
    void shouldNotCallExecutableForUnknownLabelAndHaveSuggestion() {
        // given
        String bukkitLabel = "unreg";
        String[] bukkitArgs = {"testPlayer"};
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        given(command.getLabels()).willReturn(Collections.singletonList("test_cmd"));
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList())).willReturn(
            new FoundCommandResult(command, asList("unreg"), asList("testPlayer"), 0.01, UNKNOWN_LABEL));

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        verify(commandMapper).mapPartsToCommand(sender, asList("unreg", "testPlayer"));
        verify(command, never()).getExecutableCommand();
        verify(messages).send(sender, MessageKey.UNKNOWN_COMMAND);
        ArgumentCaptor<String> cmdCaptor = ArgumentCaptor.forClass(String.class);
        verify(messages).send(eq(sender), eq(MessageKey.COMMAND_DID_YOU_MEAN), cmdCaptor.capture());
        assertThat(cmdCaptor.getValue(), containsString("test_cmd"));
        verify(messages).send(eq(sender), eq(MessageKey.COMMAND_SEE_HELP), anyString());
        verify(sender, never()).sendMessage(anyString());
    }

    @Test
    void shouldNotCallExecutableForUnknownLabelAndNotSuggestCommand() {
        // given
        String bukkitLabel = "unreg";
        String[] bukkitArgs = {"testPlayer"};
        CommandSender sender = mock(CommandSender.class);
        CommandDescription command = mock(CommandDescription.class);
        given(commandMapper.mapPartsToCommand(any(CommandSender.class), anyList())).willReturn(
            new FoundCommandResult(command, asList("unreg"), asList("testPlayer"), 1.0, UNKNOWN_LABEL));

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        verify(commandMapper).mapPartsToCommand(sender, asList("unreg", "testPlayer"));
        verify(command, never()).getExecutableCommand();
        verify(messages).send(sender, MessageKey.UNKNOWN_COMMAND);
        verify(messages).send(eq(sender), eq(MessageKey.COMMAND_SEE_HELP), anyString());
        verify(sender, never()).sendMessage(anyString());
    }

    @Test
    void shouldStripWhitespace() {
        // given
        String bukkitLabel = "AuthMe";
        String[] bukkitArgs = {" ", "", "REGISTER", "  ", "testArg", " "};
        CommandSender sender = mock(CommandSender.class);

        CommandDescription command = mock(CommandDescription.class);
        doReturn(TestRegisterCommand.class).when(command).getExecutableCommand();
        given(commandMapper.mapPartsToCommand(eq(sender), anyList()))
            .willReturn(new FoundCommandResult(command, asList("AuthMe", "REGISTER"), asList("testArg"), 0.0, SUCCESS));

        // when
        handler.processCommand(sender, bukkitLabel, bukkitArgs);

        // then
        ExecutableCommand executableCommand = mockedCommands.get(TestRegisterCommand.class);
        verify(commandMapper).mapPartsToCommand(sender, asList("AuthMe", "REGISTER", "testArg"));
        verify(executableCommand).executeCommand(sender, asList("testArg"));
        verify(sender, never()).sendMessage(anyString());
    }

}
