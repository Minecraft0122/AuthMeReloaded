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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

/**
 * Test for {@link DialogWindowService}.
 */
@ExtendWith(MockitoExtension.class)
class DialogWindowServiceTest {

    @InjectMocks
    private DialogWindowService dialogWindowService;

    @Mock
    private CommonService commonService;

    @Mock
    private Messages messages;

    @Mock
    private EmailService emailService;

    @Mock
    private PermissionsManager permissionsManager;

    @Test
    void shouldBuildPostJoinLoginDialogWithForgotPasswordButtonWhenEmailServiceConfigured() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);
        given(commonService.retrieveSingleMessage(eq(player), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_FORGOT_PASSWORD_BUTTON)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(false);
        given(emailService.hasAllInformation()).willReturn(true);

        // when
        DialogWindowSpec dialog = dialogWindowService.createLoginDialog(player);

        // then
        assertThat(dialog.title(), is("dialog.login.title"));
        assertThat(dialog.primaryButtonLabel(), is("dialog.login.button"));
        assertThat(dialog.secondaryButtonLabel(), is("dialog.login.recovery_button"));
        assertThat(dialog.showSecondaryButton(), is(true));
        assertThat(dialog.secondaryButtonCommand(), is("email recover $(email)"));
        assertThat(dialog.canCloseWithEscape(), is(false));
        assertThat(dialog.body(), is("dialog.login.body"));
        assertThat(dialog.inputs().stream().map(input -> input.id()).toList(), contains("password", "email"));
    }

    @Test
    void shouldNotShowForgotPasswordButtonWhenEmailServiceNotConfigured() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);
        given(commonService.retrieveSingleMessage(eq(player), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_FORGOT_PASSWORD_BUTTON)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(false);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(false);
        given(emailService.hasAllInformation()).willReturn(false);

        // when — email service not configured: recovery must not appear regardless of the flag
        DialogWindowSpec dialog = dialogWindowService.createLoginDialog(player);

        // then
        assertThat(dialog.showSecondaryButton(), is(false));
        assertThat(dialog.secondaryButtonCommand(), is(nullValue()));
        assertThat(dialog.inputs().stream().map(input -> input.id()).toList(), contains("password"));
    }

    @Test
    void shouldBuildPostJoinLoginDialogWithoutForgotPasswordButtonWhenDisabledByConfig() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);
        given(commonService.retrieveSingleMessage(eq(player), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_FORGOT_PASSWORD_BUTTON)).willReturn(false);
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(false);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(false);

        // when — disabled by config even when email service is available
        DialogWindowSpec dialog = dialogWindowService.createLoginDialog(player);

        // then
        assertThat(dialog.showSecondaryButton(), is(false));
        assertThat(dialog.secondaryButtonCommand(), is(nullValue()));
        assertThat(dialog.body(), is(nullValue()));
        assertThat(dialog.inputs().stream().map(input -> input.id()).toList(), contains("password"));
    }

    @Test
    void shouldBuildPostJoinRegisterDialogWithEmailBeforePasswordForMandatoryEmailFlow() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);
        given(commonService.retrieveSingleMessage(eq(player), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(false);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(false);

        // when
        DialogWindowSpec dialog = dialogWindowService.createRegisterDialog(
            player, RegistrationType.PASSWORD, RegisterSecondaryArgument.EMAIL_MANDATORY);

        // then — email comes before password for mandatory email flow
        assertThat(dialog.inputs().stream().map(input -> input.id()).toList(), contains("email", "password"));
    }

    @Test
    void shouldBuildPostJoinRegisterDialogForOptionalEmailFlow() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);
        given(commonService.retrieveSingleMessage(eq(player), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(false);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(false);

        // when
        DialogWindowSpec dialog = dialogWindowService.createRegisterDialog(
            player, RegistrationType.PASSWORD, RegisterSecondaryArgument.EMAIL_OPTIONAL);

        // then — password first, then optional email
        assertThat(dialog.title(), is("dialog.register.title"));
        assertThat(dialog.primaryButtonLabel(), is("dialog.register.button"));
        assertThat(dialog.showSecondaryButton(), is(false));
        assertThat(dialog.canCloseWithEscape(), is(false));
        assertThat(dialog.inputs().stream().map(input -> input.id()).toList(), contains("password", "email"));
    }

    @Test
    void shouldBuildPreJoinLoginDialogWithCancelButtonWhenEmailServiceNotConfigured() {
        // given
        given(messages.retrieveSingle(eq("Bobby"), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_FORGOT_PASSWORD_BUTTON)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_SHOW_CANCEL_BUTTON)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_ALLOW_CLOSE_WITH_ESCAPE)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(false);
        given(emailService.hasAllInformation()).willReturn(false);

        // when — email not configured: no recovery, cancel button shown instead
        DialogWindowSpec dialog = dialogWindowService.createPreJoinLoginDialog("Bobby");

        // then
        assertThat(dialog.title(), is("dialog.login.title"));
        assertThat(dialog.primaryButtonLabel(), is("dialog.login.button"));
        assertThat(dialog.secondaryButtonLabel(), is("dialog.button.cancel"));
        assertThat(dialog.showSecondaryButton(), is(true));
        assertThat(dialog.canCloseWithEscape(), is(true));
        assertThat(dialog.body(), is("dialog.login.body"));
        assertThat(dialog.buttonColumns(), is(2));
        assertThat(dialog.inputs().stream().map(input -> input.id()).toList(), contains("password"));
        assertThat(dialog.secondaryButtonCommand(), is(nullValue()));
    }

    @Test
    void shouldBuildPreJoinLoginDialogWithRecoveryButtonWhenEmailServiceConfigured() {
        // given
        given(messages.retrieveSingle(eq("Bobby"), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_FORGOT_PASSWORD_BUTTON)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(false);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(false);
        given(emailService.hasAllInformation()).willReturn(true);

        // when — email configured: recovery button shown, cancel suppressed, email field present
        DialogWindowSpec dialog = dialogWindowService.createPreJoinLoginDialog("Bobby");

        // then — email field is on a separate recovery dialog now; only password on login dialog
        assertThat(dialog.secondaryButtonLabel(), is("dialog.login.recovery_button"));
        assertThat(dialog.showSecondaryButton(), is(true));
        assertThat(dialog.canCloseWithEscape(), is(false));
        assertThat(dialog.secondaryButtonCommand(), is(notNullValue()));
        assertThat(dialog.inputs().stream().map(input -> input.id()).toList(), contains("password"));
    }

    @Test
    void shouldKeepStackedButtonsInPreJoinRegisterDialogWhenBodyIsReplaced() {
        // given
        given(messages.retrieveSingle(eq("Bobby"), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        given(commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_SHOW_CANCEL_BUTTON)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.PRE_JOIN_DIALOG_ALLOW_CLOSE_WITH_ESCAPE)).willReturn(true);
        given(commonService.getProperty(RegistrationSettings.DIALOG_SHOW_BODY)).willReturn(false);
        given(commonService.getProperty(RegistrationSettings.DIALOG_STACK_BUTTONS_VERTICALLY)).willReturn(true);

        // when
        DialogWindowSpec dialog = dialogWindowService.createPreJoinRegisterDialog(
            "Bobby", RegistrationType.PASSWORD, RegisterSecondaryArgument.CONFIRMATION).withBody("error");

        // then
        assertThat(dialog.body(), is("error"));
        assertThat(dialog.showSecondaryButton(), is(true));
        assertThat(dialog.buttonColumns(), is(1));
    }

    @Test
    void shouldBuildEmailMenuWithTranslatedLabelsOfPermittedOperations() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);
        given(commonService.retrieveSingleMessage(eq(player), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());
        Set<PlayerPermission> permitted = Set.of(PlayerPermission.SEE_EMAIL, PlayerPermission.ADD_EMAIL,
            PlayerPermission.RECOVER_EMAIL);
        given(permissionsManager.hasPermission(eq(player), any(PlayerPermission.class)))
            .willAnswer(invocation -> permitted.contains(invocation.getArgument(1, PlayerPermission.class)));

        // when
        DialogMenuSpec menu = dialogWindowService.createEmailMenuDialog(player);

        // then
        assertThat(menu.title(), is("dialog.email.title"));
        assertThat(menu.cancelButtonLabel(), is("dialog.button.cancel"));
        assertThat(menu.canCloseWithEscape(), is(true));
        assertThat(menu.buttons().stream().map(DialogButtonSpec::label).toList(),
            contains("dialog.email.show", "dialog.email.add", "dialog.email.recover",
                "dialog.email.code", "dialog.email.setpassword"));
        assertThat(menu.buttons().get(0).command(), is(List.of("email", "show")));
        assertThat(menu.buttons().get(1).command(), is(List.of("email", "add")));
        assertThat(menu.buttons().get(2).command(), is(List.of("email", "recover")));
    }

    @Test
    void shouldReturnNoEmailMenuWhenNoOperationIsPermitted() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);

        // when
        DialogMenuSpec menu = dialogWindowService.createEmailMenuDialog(player);

        // then
        assertThat(menu, is(nullValue()));
    }

    @Test
    void shouldBuildTranslatedEmailAddForm() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);
        given(commonService.retrieveSingleMessage(eq(player), any(MessageKey.class)))
            .willAnswer(invocation -> invocation.getArgument(1, MessageKey.class).getKey());

        // when
        DialogWindowSpec dialog = dialogWindowService.createEmailOperationDialog(player, "add");

        // then
        assertThat(dialog.title(), is("dialog.email.add"));
        assertThat(dialog.primaryButtonLabel(), is("dialog.email.submit"));
        assertThat(dialog.secondaryButtonLabel(), is("dialog.button.cancel"));
        assertThat(dialog.showSecondaryButton(), is(true));
        assertThat(dialog.canCloseWithEscape(), is(true));
        assertThat(dialog.buttonColumns(), is(2));
        assertThat(dialog.inputs().stream().map(DialogInputSpec::id).toList(), contains("email", "confirm"));
        assertThat(dialog.inputs().stream().map(DialogInputSpec::label).toList(),
            contains("dialog.email.email_field", "dialog.email.confirm_field"));
    }

    @Test
    void shouldReturnNoEmailFormForOperationHandledInChat() {
        // given
        Player player = org.mockito.Mockito.mock(Player.class);

        // when
        DialogWindowSpec dialog = dialogWindowService.createEmailOperationDialog(player, "show");

        // then
        assertThat(dialog, is(nullValue()));
    }
}
