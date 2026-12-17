package com.odeysys.admin.auth.service;

import com.odeysys.admin.auth.dto.AdminLoginRequest;
import com.odeysys.admin.auth.dto.AdminLoginResponse;
import com.odeysys.admin.auth.dto.LoggedUserResponse;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.repository.AdminLoginRepository;
import com.odeysys.admin.auth.repository.AdminLoginRepository.OrganizationState;
import com.odeysys.admin.auth.repository.AdminLoginRepository.UserGroup;
import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.UnauthorizedException;
import com.odeysys.common.otp.service.OtpService;
import com.odeysys.common.otp.service.OtpService.AvailableChannel;
import com.odeysys.common.otp.service.TrustedDeviceService;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.security.LoginAttemptService.LoginLockStoreUnavailableException;
import com.odeysys.common.security.PasswordExpiryPolicy;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Check order and messages of the ported legacy admin login. */
class AdminLoginServiceTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(4);
    private static final String HASH = ENCODER.encode("secret");
    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 11, 1, 9, 0);

    private final UserRepository users = mock(UserRepository.class);
    private final AdminLoginRepository queries = mock(AdminLoginRepository.class);
    private final LoginAttemptService attempts = mock(LoginAttemptService.class);
    private final PasswordExpiryPolicy expiry = mock(PasswordExpiryPolicy.class);
    private final TrustedDeviceService devices = mock(TrustedDeviceService.class);
    private final OtpService otp = mock(OtpService.class);
    private final AdminLoginService service =
            new AdminLoginService(users, queries, attempts, expiry, devices, otp, ENCODER);

    private User user;
    private MockHttpServletRequest http;

    @BeforeEach
    void setUp() {
        user = mock(User.class);
        when(user.getUserId()).thenReturn(9);
        when(user.getUserAlias()).thenReturn("admin1");
        when(user.getPassword()).thenReturn(HASH);
        when(user.getUserType()).thenReturn(1);
        when(user.getUserStatus()).thenReturn(1);
        when(user.getDisableSignIn()).thenReturn(1);
        when(user.getFirstName()).thenReturn("Ann");
        when(user.getLastName()).thenReturn(null);
        when(user.getEmail()).thenReturn("ann@example.com");
        when(user.getLastModifiedPassTime()).thenReturn(PASSWORD_CHANGED);
        when(queries.findLoginUserIds("admin1")).thenReturn(List.of(9));
        when(users.findById(9)).thenReturn(Optional.of(user));
        when(queries.findRoleNames(9)).thenReturn(List.of("Ops"));
        when(otp.isAdminEnabled()).thenReturn(false);
        when(attempts.maxAttempts()).thenReturn(5);
        http = new MockHttpServletRequest();
        http.setRemoteAddr("10.0.0.5");
    }

    private static AdminLoginRequest request(String userName, String password) {
        return new AdminLoginRequest(userName, password, "fp-1");
    }

    private static void assertRefused(Class<? extends AppException> type, String message, Executable call) {
        AppException e = assertThrows(type, call);
        assertThat(e.getMessage()).isEqualTo(message);
    }

    @Test
    void successStoresSessionUserAndReturnsNewSessionId() {
        MockHttpSession oldSession = new MockHttpSession();
        http.setSession(oldSession);

        AdminLoginResponse response = service.login(request(" admin1 ", " secret "), http);

        assertThat(oldSession.isInvalid()).isTrue();
        assertThat(response.viewForm()).isEqualTo(AdminLoginResponse.DASHBOARD_VIEW);
        assertThat(response.signature()).isNull();
        assertThat(response.sessionId()).isEqualTo(http.getSession(false).getId()).isNotEqualTo(oldSession.getId());
        AdminSessionUser sessionUser =
                (AdminSessionUser) http.getSession(false).getAttribute(SessionAttributes.LOGGEDIN_USER);
        assertThat(sessionUser.getUserId()).isEqualTo(9);
        assertThat(sessionUser.getUserName()).isEqualTo("Ann null");
        assertThat(sessionUser.getUserAlias()).isEqualTo("admin1");
        assertThat(sessionUser.getClientIp()).isEqualTo("10.0.0.5");
        assertThat(sessionUser.getSiteName()).isEqualTo("techtree");
        assertThat(sessionUser.getUserRoles()).containsExactly("Ops");
        assertThat(sessionUser.getRoles()).containsExactly("ADMIN");
        assertThat(http.getSession(false).getAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE))
                .isEqualTo(PASSWORD_CHANGED);
        verify(attempts).reset(9);
    }

    @Test
    void unknownUserOrDuplicateAliasIsInvalidCredentialsWithLegacyTrailingSpace() {
        when(queries.findLoginUserIds("nobody")).thenReturn(List.of());
        assertRefused(UnauthorizedException.class, "Invalid credentials, Please try again. ",
                () -> service.login(request("nobody", "secret"), http));

        when(queries.findLoginUserIds("twice")).thenReturn(List.of(1, 2));
        assertRefused(UnauthorizedException.class, "Invalid credentials, Please try again. ",
                () -> service.login(request("twice", "secret"), http));
    }

    @Test
    void agentsDisabledAndInactiveUsersAreNotAuthorizedBeforeThePasswordIsChecked() {
        when(user.getUserType()).thenReturn(User.TYPE_AGENT);
        assertRefused(UnauthorizedException.class, AdminLoginService.NOT_AUTHORIZED,
                () -> service.login(request("admin1", "wrong"), http));

        when(user.getUserType()).thenReturn(1);
        when(user.getDisableSignIn()).thenReturn(0);
        assertRefused(UnauthorizedException.class, AdminLoginService.NOT_AUTHORIZED,
                () -> service.login(request("admin1", "secret"), http));

        when(user.getDisableSignIn()).thenReturn(1);
        when(user.getUserStatus()).thenReturn(0);
        assertRefused(UnauthorizedException.class, AdminLoginService.NOT_AUTHORIZED,
                () -> service.login(request("admin1", "secret"), http));
        verify(attempts, never()).recordFailure(anyInt());
    }

    @Test
    void emailAsUserNameIsRefused() {
        when(queries.findLoginUserIds("a@b.c")).thenReturn(List.of(9));
        when(user.getUserAlias()).thenReturn("a@b.c");
        assertRefused(UnauthorizedException.class, AdminLoginService.EMAIL_AS_USER_NAME,
                () -> service.login(request("a@b.c", "secret"), http));
    }

    @Test
    void wrongPasswordCountsAFailureAndForgetsTheDeviceAtTheLimit() {
        when(attempts.recordFailure(9)).thenReturn(5);

        assertRefused(UnauthorizedException.class, "Invalid credentials, Please try again.",
                () -> service.login(request("admin1", "wrong"), http));

        verify(devices).forget(9, "fp-1");
        assertThat(http.getSession(false)).isNull();
    }

    @Test
    void lockedUserIsRefusedEvenWithTheRightPassword() {
        when(attempts.isLocked(9)).thenReturn(true);
        when(attempts.recordFailure(9)).thenReturn(6);
        assertRefused(UnauthorizedException.class, "Invalid credentials, Please try again.",
                () -> service.login(request("admin1", "secret"), http));
    }

    @Test
    void redisDownIsReportedWithTheLegacyMessage() {
        when(attempts.isLocked(9)).thenThrow(new LoginLockStoreUnavailableException(new RuntimeException("down")));
        assertRefused(UnauthorizedException.class, "ERROR:547 Please report to the system admin ",
                () -> service.login(request("admin1", "secret"), http));
    }

    @Test
    void expiredPasswordIs403AndOnlyThisSessionMayChangeIt() {
        when(expiry.isExpired(user)).thenReturn(true);

        assertRefused(ForbiddenException.class, AdminLoginService.PASSWORD_EXPIRED,
                () -> service.login(request("admin1", "secret"), http));

        assertThat(http.getSession(false).getAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID)).isEqualTo(9);
        assertThat(http.getSession(false).getAttribute(SessionAttributes.LOGGEDIN_USER)).isNull();
        verify(attempts, never()).reset(anyInt());
    }

    @Test
    void untrustedDeviceWithAdminOtpOnAnswersTheChannels() {
        AvailableChannel sms = new AvailableChannel(1, "SMS", "***12", "sms");
        when(otp.isAdminEnabled()).thenReturn(true);
        when(devices.isTrusted(9, "fp-1")).thenReturn(false);
        when(otp.availableChannels(user)).thenReturn(Set.of(sms));
        when(otp.signature(user)).thenReturn("sig");

        AdminLoginResponse response = service.login(request("admin1", "secret"), http);

        assertThat(response.viewForm()).isEqualTo("otpChannel");
        assertThat(response.signature()).isEqualTo("sig");
        assertThat(response.userId()).isEqualTo(9);
        assertThat(response.availableChannels()).containsExactly(sms);
        assertThat(http.getSession(false).getAttribute(SessionAttributes.OTP_PENDING_USER_ID)).isEqualTo(9);
        assertThat(http.getSession(false).getAttribute(SessionAttributes.LOGGEDIN_USER)).isNull();
        verify(attempts, never()).reset(anyInt());
    }

    @Test
    void portalOtpSwitchDoesNotApplyToAdmins() {
        when(otp.isEnabled()).thenReturn(true);
        when(otp.isAdminEnabled()).thenReturn(false);

        AdminLoginResponse response = service.login(request("admin1", "secret"), http);

        assertThat(response.viewForm()).isEqualTo(AdminLoginResponse.DASHBOARD_VIEW);
    }

    @Test
    void otpChannelFailureIsTheLegacyUnexpectedError() {
        when(otp.isAdminEnabled()).thenReturn(true);
        when(otp.availableChannels(user)).thenThrow(new IllegalStateException("boom"));
        assertRefused(UnauthorizedException.class, AdminLoginService.UNEXPECTED_ERROR,
                () -> service.login(request("admin1", "secret"), http));
    }

    @Test
    void companyStaffNeedActiveOrganizationAndParents() {
        when(user.getUserType()).thenReturn(2);
        when(queries.findGroupsOfUser(9)).thenReturn(List.of(new UserGroup(30, 20)));
        // A non-branch organization (type 3): its own org, its branch (group 20) and the company (group 10).
        when(queries.findOrganizationOfGroup(30)).thenReturn(Optional.of(new OrganizationState(1, 3)));
        when(queries.findOrganizationOfGroup(20)).thenReturn(Optional.of(new OrganizationState(1, 2)));
        when(queries.findGroup(20)).thenReturn(Optional.of(new UserGroup(20, 10)));
        when(queries.findOrganizationOfGroup(10)).thenReturn(Optional.of(new OrganizationState(1, 1)));
        assertThat(service.isParentActivated(user)).isTrue();

        when(queries.findOrganizationOfGroup(10)).thenReturn(Optional.of(new OrganizationState(0, 1)));
        assertThat(service.isParentActivated(user)).isFalse();

        when(queries.findOrganizationOfGroup(10)).thenReturn(Optional.empty());
        assertThat(service.isParentActivated(user)).isFalse();
    }

    @Test
    void branchOrganizationOnlyNeedsItsDirectParent() {
        when(user.getUserType()).thenReturn(4);
        when(queries.findGroupsOfUser(9)).thenReturn(List.of(new UserGroup(20, 10)));
        when(queries.findOrganizationOfGroup(20)).thenReturn(Optional.of(new OrganizationState(1, 2)));
        when(queries.findOrganizationOfGroup(10)).thenReturn(Optional.of(new OrganizationState(1, 1)));
        assertThat(service.isParentActivated(user)).isTrue();

        when(queries.findOrganizationOfGroup(20)).thenReturn(Optional.of(new OrganizationState(0, 2)));
        assertThat(service.isParentActivated(user)).isFalse();
    }

    @Test
    void inactiveParentMeansNotAuthorized() {
        when(user.getUserType()).thenReturn(2);
        when(queries.findGroupsOfUser(9)).thenReturn(List.of(new UserGroup(30, 20)));
        when(queries.findOrganizationOfGroup(30)).thenReturn(Optional.empty());
        assertRefused(UnauthorizedException.class, AdminLoginService.NOT_AUTHORIZED,
                () -> service.login(request("admin1", "secret"), http));
    }

    @Test
    void superAdminSkipsTheOrganizationCheck() {
        assertThat(service.isParentActivated(user)).isTrue();
        verify(queries, never()).findGroupsOfUser(anyInt());
    }

    @Test
    void userDetailsUsesTheFirstRoleOrMinusOne() {
        AdminSessionUser sessionUser = AdminSessionUser.builder().userId(9).userType(2).userAlias("admin1")
                .userName("Ann Lee").email("ann@example.com").build();
        when(queries.findFirstRoleId(9)).thenReturn(Optional.of(4));
        assertThat(service.userDetails(sessionUser))
                .isEqualTo(new LoggedUserResponse(9, 4, "admin1", "Ann Lee", "ann@example.com", null, 2));

        when(queries.findFirstRoleId(9)).thenReturn(Optional.empty());
        assertThat(service.userDetails(sessionUser).roleId()).isEqualTo(-1);
    }

    @Test
    void otpCompletionStartsTheSession() {
        service.completeOtpLogin(9, http);
        assertThat(http.getSession(false).getAttribute(SessionAttributes.LOGGEDIN_USER))
                .isInstanceOf(AdminSessionUser.class);
        verify(attempts).reset(9);
    }
}
