package com.odeysys.admin.auth.service;

import com.odeysys.admin.auth.dto.ChangePasswordRequest;
import com.odeysys.admin.auth.dto.ExpiredPasswordRequest;
import com.odeysys.admin.auth.dto.ResetLinkRequest;
import com.odeysys.admin.auth.dto.ResetLinkResponse;
import com.odeysys.admin.auth.dto.ResetPasswordRequest;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.repository.AdminPasswordRepository;
import com.odeysys.admin.auth.repository.AdminPasswordRepository.Account;
import com.odeysys.admin.auth.repository.AdminPasswordRepository.Link;
import com.odeysys.admin.auth.service.AdminPasswordService.ResetRefusedException;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.UnauthorizedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.security.password.PasswordHistoryService;
import com.odeysys.common.security.password.PasswordPolicy;
import com.odeysys.common.user.service.UserPasswordService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Rules, order of checks and messages of the ported admin password flows. */
class AdminPasswordServiceTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(4);
    private static final String HASH = ENCODER.encode("Old#pass1");
    private static final String GOOD = "New#pass12";

    private final AdminPasswordRepository repository = mock(AdminPasswordRepository.class);
    private final PasswordPolicy policy = mock(PasswordPolicy.class);
    private final PasswordHistoryService history = mock(PasswordHistoryService.class);
    private final UserPasswordService passwords = mock(UserPasswordService.class);
    private final LoginAttemptService attempts = mock(LoginAttemptService.class);
    private final MailService mail = mock(MailService.class);
    private final AdminProperties properties = new AdminProperties("https://admin.example",
            new AdminProperties.Mail("noreply@example.com", "123", "help@example.com"), null, null);
    private final AdminPasswordService service = new AdminPasswordService(repository, policy, history, passwords,
            ENCODER, attempts, mail, properties);

    private final AdminSessionUser user = AdminSessionUser.builder().userId(9).userType(2).build();

    @BeforeEach
    void setUp() {
        when(passwords.currentHash(9)).thenReturn(HASH);
        when(passwords.changePassword(eq(9), anyString())).thenReturn(true);
        when(policy.check(anyString(), anyString(), anyString())).thenReturn(Optional.empty());
        when(policy.check(anyString(), anyString())).thenReturn(Optional.empty());
        when(attempts.maxAttempts()).thenReturn(5);
        when(mail.render(anyString(), any())).thenReturn("<html/>");
        when(mail.sendHtml(anyString(), anyString(), any())).thenReturn(true);
    }

    private static String b64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    // ---------------------------------------------------------------- change password

    @Test
    void changePasswordSucceedsAndEndsTheSession() {
        MockHttpSession session = new MockHttpSession();
        var response = service.changePassword(user, new ChangePasswordRequest("Old#pass1", GOOD, GOOD, "9"), session);
        assertThat(response.message()).isEqualTo("Password changed successfully");
        assertThat(session.isInvalid()).isTrue();
        verify(passwords).changePassword(9, GOOD);
    }

    @Test
    void changePasswordOnlyForTheLoggedInUser() {
        assertThatThrownBy(() -> service.changePassword(user, new ChangePasswordRequest("Old#pass1", GOOD, GOOD, "10"),
                new MockHttpSession()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Password change was not successful: Please try again");
        verify(passwords, never()).changePassword(anyInt(), anyString());
    }

    @Test
    void changePasswordChecksTheOldPasswordFirstWithTheLegacyPrefix() {
        assertThatThrownBy(() -> service.changePassword(user, new ChangePasswordRequest("wrong", GOOD, GOOD, "9"),
                new MockHttpSession()))
                .hasMessage("Password change was not successful: Old password is wrong, Please enter correct password");
        verify(policy, never()).check(anyString(), anyString(), anyString());
    }

    @Test
    void changePasswordReportsThePolicyAndReuse() {
        when(policy.check(GOOD, "other", HASH))
                .thenReturn(Optional.of("New password does not match confirmation password."));
        assertThatThrownBy(() -> service.changePassword(user, new ChangePasswordRequest("Old#pass1", GOOD, "other", "9"),
                new MockHttpSession()))
                .hasMessage("Password change was not successful: New password does not match confirmation password.");

        when(history.isReused(9, GOOD)).thenReturn(true);
        assertThatThrownBy(() -> service.changePassword(user, new ChangePasswordRequest("Old#pass1", GOOD, GOOD, "9"),
                new MockHttpSession()))
                .hasMessage("Password change was not successful: You cannot reuse one of your recent passwords");
    }

    // ---------------------------------------------------------------- expired password

    @Test
    void expiredPasswordNeedsTheExpiredLoginOfThisSession() {
        assertThatThrownBy(() -> service.changeExpiredPassword(new MockHttpSession(),
                new ExpiredPasswordRequest(GOOD, null, null, "9")))
                .isInstanceOf(UnauthorizedException.class);
        verify(passwords, never()).changePassword(anyInt(), anyString());
    }

    @Test
    void expiredPasswordChangesThePendingUserOnly() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID, 9);

        var response = service.changeExpiredPassword(session, new ExpiredPasswordRequest(GOOD, null, null, "77"));

        assertThat(response.message()).isEqualTo("Password changed successfully");
        verify(passwords).changePassword(9, GOOD);
        assertThat(session.getAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID)).isNull();
    }

    @Test
    void expiredPasswordReuseHasItsOwnLegacyMessage() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID, 9);
        when(history.isReused(9, GOOD)).thenReturn(true);
        assertThatThrownBy(() -> service.changeExpiredPassword(session, new ExpiredPasswordRequest(GOOD, null, null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("The new password must be different from your recently used passwords.");
    }

    // ---------------------------------------------------------------- forgot password

    @Test
    void unknownOrInactiveUserIsWrongDetails() {
        when(repository.findAccount("nobody")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.sendResetLink("nobody"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Wrong Details, please re-enter to continue.");

        when(repository.findAccount("off")).thenReturn(Optional.of(new Account(9, "off", "A", "B", "a@b.c", 0, 2)));
        assertThatThrownBy(() -> service.sendResetLink("off")).hasMessage("Wrong Details, please re-enter to continue.");
    }

    @SuppressWarnings("unchecked")
    @Test
    void firstRequestMailsANewLinkToTheUserEmailAndStoresIt() {
        when(repository.findAccount("ann")).thenReturn(Optional.of(new Account(9, "ann", "Ann", null, "ann@b.c", 1, 2)));
        when(repository.findOrganizationId(9)).thenReturn(Optional.of("BR1"));
        when(repository.findOrganizationName("BR1")).thenReturn("Branch One");
        when(repository.latestOpenLink(9)).thenReturn(Optional.empty());

        service.sendResetLink("ann");

        ArgumentCaptor<Map<String, String>> values = ArgumentCaptor.forClass(Map.class);
        verify(mail).render(eq("mail/adminChangeForgetPassword.html"), values.capture());
        String link = values.getValue().get("xxxPasswordResetLink");
        assertThat(link).startsWith("https://admin.example/auth/reset?uid=" + b64("9") + "&token=");
        assertThat(values.getValue()).containsEntry("xxxContactPersonName", "Ann ")
                .containsEntry("xxxagencyxxx", "BR1")
                .containsEntry("xxxDashboardLogoImg", "https://admin.example/static/images/dashboard_logo.jpg");
        verify(mail).sendHtml("Forgot Password Branch One", "<html/>", List.of("ann@b.c"));
        verify(repository).insertLink(eq("BR1"), eq(9), anyString(), eq(link));
    }

    @Test
    void superAdminLinksUseTheLegacyAdminOrganization() {
        when(repository.findAccount("root")).thenReturn(Optional.of(new Account(1, "root", "R", "S", "r@b.c", 1, 1)));
        when(repository.latestOpenLink(1)).thenReturn(Optional.empty());
        service.sendResetLink("root");
        verify(repository).insertLink(eq("admin"), eq(1), anyString(), anyString());
        verify(repository, never()).findOrganizationId(anyInt());
    }

    @Test
    void openLinkIsMailedAgainUntilTheLimitThenMailNotSent() {
        when(repository.findAccount("ann")).thenReturn(Optional.of(new Account(9, "ann", "Ann", "Lee", "ann@b.c", 1, 2)));
        when(repository.latestOpenLink(9)).thenReturn(Optional.of(new Link(4, "tok", 5, 9)));
        service.sendResetLink("ann");
        verify(repository).incrementLinkAttempts(4, 9);

        when(repository.latestOpenLink(9)).thenReturn(Optional.of(new Link(4, "tok", 6, 9)));
        assertThatThrownBy(() -> service.sendResetLink("ann"))
                .isInstanceOf(LegacyApiException.class).hasMessage("Mail not send.");
    }

    @Test
    void mailFailureStoresNoLink() {
        when(repository.findAccount("ann")).thenReturn(Optional.of(new Account(9, "ann", "Ann", "Lee", "ann@b.c", 1, 2)));
        when(repository.latestOpenLink(9)).thenReturn(Optional.empty());
        when(mail.sendHtml(anyString(), anyString(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.sendResetLink("ann")).hasMessage("Mail not send.");
        verify(repository, never()).insertLink(any(), anyInt(), any(), any());
    }

    // ---------------------------------------------------------------- reset link

    @Test
    void linkCheckAnswersTheLegacyMessages() {
        assertThat(service.checkLink(new ResetLinkRequest(null, b64("9"))))
                .isEqualTo(ResetLinkResponse.failed("Link is not valid."));
        assertThat(service.checkLink(new ResetLinkRequest("tok", b64("abc"))).message()).isEqualTo("Link is not valid.");

        when(repository.findOpenLink(9, "tok")).thenReturn(Optional.empty());
        assertThat(service.checkLink(new ResetLinkRequest("tok", b64("9"))).message())
                .isEqualTo("Link has been expired or not valid.");

        when(repository.findOpenLink(9, "tok")).thenReturn(Optional.of(new Link(4, "tok", 1, 9)));
        assertThat(service.checkLink(new ResetLinkRequest("tok", b64("9"))))
                .isEqualTo(new ResetLinkResponse("tok", "9", "OK"));
    }

    @Test
    void resetNeedsAValidLinkBeforeAnyPasswordRule() {
        when(repository.findOpenLink(9, "tok")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.resetPassword(new ResetPasswordRequest(GOOD, null, b64("9"), "tok", GOOD)))
                .isInstanceOf(ResetRefusedException.class).hasMessage("Error");
        verify(policy, never()).check(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.resetPassword(new ResetPasswordRequest(GOOD, null, "", "tok", GOOD)))
                .hasMessage("Link is not valid.");
    }

    @Test
    void resetChangesThePasswordAndClosesTheLinks() {
        when(repository.findOpenLink(9, "tok")).thenReturn(Optional.of(new Link(4, "tok", 1, 9)));

        var response = service.resetPassword(new ResetPasswordRequest(GOOD, null, b64("9"), "tok", GOOD));

        assertThat(response.message()).isEqualTo("Password Reset successfully");
        verify(passwords).changePassword(9, GOOD);
        verify(repository).closeOpenLinks(9);
    }

    @Test
    void resetReportsPolicyAndReuse() {
        when(repository.findOpenLink(9, "tok")).thenReturn(Optional.of(new Link(4, "tok", 1, 9)));
        when(policy.check(GOOD, "x", HASH)).thenReturn(Optional.of("New password does not match confirmation password."));
        assertThatThrownBy(() -> service.resetPassword(new ResetPasswordRequest(GOOD, null, b64("9"), "tok", "x")))
                .hasMessage("New password does not match confirmation password.");

        when(history.isReused(9, GOOD)).thenReturn(true);
        assertThatThrownBy(() -> service.resetPassword(new ResetPasswordRequest(GOOD, null, b64("9"), "tok", GOOD)))
                .hasMessage("You cannot reuse one of your recent passwords.");
        verify(repository, never()).closeOpenLinks(anyInt());
    }
}
