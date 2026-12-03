package com.odeysys.portal.auth.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.PasswordExpiredException;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.security.LoginAttemptService.LoginLockStoreUnavailableException;
import com.odeysys.common.security.PasswordExpiryPolicy;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.otp.service.OtpService;
import com.odeysys.common.otp.service.TrustedDeviceService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.dto.LoginRequest;
import com.odeysys.portal.auth.dto.LoginResponse;
import com.odeysys.portal.auth.repository.AgentLoginRepository;
import com.odeysys.portal.auth.repository.AgentLoginRepository.CompanyDetails;
import com.odeysys.portal.auth.repository.AgentLoginRepository.OrganizationStatus;
import com.odeysys.portal.auth.service.AgentLoginService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Check order and messages of the ported legacy login. */
class AgentLoginServiceTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(4);
    private static final String HASH = ENCODER.encode("secret");
    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 11, 1, 9, 0);

    private final UserRepository users = mock(UserRepository.class);
    private final AgentLoginRepository queries = mock(AgentLoginRepository.class);
    private final LoginAttemptService attempts = mock(LoginAttemptService.class);
    private final PasswordExpiryPolicy expiry = mock(PasswordExpiryPolicy.class);
    private final TrustedDeviceService devices = mock(TrustedDeviceService.class);
    private final OtpService otp = mock(OtpService.class);
    private final AgentLoginService service =
            new AgentLoginService(users, queries, attempts, expiry, devices, otp, ENCODER, "node-1");

    private User user;
    private MockHttpServletRequest http;

    @BeforeEach
    void setUp() {
        user = mock(User.class);
        when(user.getUserId()).thenReturn(7);
        when(user.getPassword()).thenReturn(HASH);
        when(user.getUserType()).thenReturn(User.TYPE_AGENT);
        when(user.getUserStatus()).thenReturn(1);
        when(user.getDisableSignIn()).thenReturn(1);
        when(user.getLastModifiedPassTime()).thenReturn(PASSWORD_CHANGED);
        when(user.legacyFullName()).thenReturn("Ann null Lee");
        when(users.findFirstByUserAlias("AG1:a@b.c")).thenReturn(Optional.of(user));
        when(queries.findOrganizationOfUser(7)).thenReturn(Optional.of(new OrganizationStatus("AG1", 1, 1)));
        when(queries.findCompanyDetails(7)).thenReturn(Optional.of(new CompanyDetails(
                "100", "Agency", "50", "Branch", "AG1", "BR1", "2", "971", "AE", "AED", 2, 1, null, false, false, false)));
        when(queries.findProductsOfGroup(100)).thenReturn(List.of(new PortalSessionUser.Product(1, "FLIGHT")));
        when(otp.isEnabled()).thenReturn(false);
        when(attempts.maxAttempts()).thenReturn(5);
        http = new MockHttpServletRequest();
    }

    private static LoginRequest request(String agencyCode, String password) {
        return new LoginRequest(" a@b.c ", password, agencyCode, "fp-1", false);
    }

    @Test
    void successStoresSessionUserAndReturnsNewSessionId() {
        MockHttpSession oldSession = new MockHttpSession();
        http.setSession(oldSession);

        LoginResponse response = service.login(request("AG1", " secret "), http);

        assertThat(oldSession.isInvalid()).isTrue();
        assertThat(response.viewForm()).isEqualTo(LoginResponse.DASHBOARD_VIEW);
        assertThat(response.sessionId()).isEqualTo(http.getSession(false).getId()).isNotEqualTo(oldSession.getId());
        PortalSessionUser sessionUser =
                (PortalSessionUser) http.getSession(false).getAttribute(SessionAttributes.LOGGEDIN_USER);
        assertThat(sessionUser.getAgencyCode()).isEqualTo("AG1");
        assertThat(sessionUser.getMappedAgencyID()).isEmpty();
        assertThat(sessionUser.getProducts()).extracting(PortalSessionUser.Product::productCode).containsExactly("FLIGHT");
        assertThat(http.getSession(false).getAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE))
                .isEqualTo(PASSWORD_CHANGED);
        verify(attempts).reset(7);
        verify(queries).insertLoginAudit(any());
    }

    @Test
    void unknownUserIsInvalidCredentials() {
        when(users.findFirstByUserAlias(any())).thenReturn(Optional.empty());
        assertLegacy400(() -> service.login(request("AG1", "secret"), http), "Invalid credentials, Please try again.");
    }

    @Test
    void wrongPasswordCountsFailureAndDropsDeviceAtLimit() {
        when(attempts.recordFailure(7)).thenReturn(5);
        assertLegacy400(() -> service.login(request("AG1", "wrong"), http), "Invalid credentials, Please try again.");
        verify(devices).forget(7, "fp-1");
        verify(attempts, never()).reset(anyInt());
    }

    @Test
    void lockedUserIsRefusedEvenWithRightPassword() {
        when(attempts.isLocked(7)).thenReturn(true);
        when(attempts.recordFailure(7)).thenReturn(5);
        assertLegacy400(() -> service.login(request("AG1", "secret"), http), "Invalid credentials, Please try again.");
    }

    @Test
    void expiredPasswordIsCheckedBeforeAgencyCode() {
        when(expiry.isExpired(user)).thenReturn(true);
        when(users.findFirstByUserAlias("OTHER:a@b.c")).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> service.login(request("OTHER", "secret"), http))
                .isInstanceOf(PasswordExpiredException.class)
                .hasMessage("Your password is expired, Please change your password to login");
    }

    @Test
    void agencyCodeMustMatchCaseSensitively() {
        when(users.findFirstByUserAlias("AG1:a@b.c")).thenReturn(Optional.of(user));
        assertLegacy400(() -> service.login(request("ag1", "secret"), http), "Invalid credentials, Please try again.");
    }

    @Test
    void inactiveAgencyIsNotAuthorized() {
        when(queries.findOrganizationOfUser(7)).thenReturn(Optional.of(new OrganizationStatus("AG1", 1, 0)));
        assertLegacy400(() -> service.login(request("AG1", "secret"), http),
                "Sorry, Your account is not authorized. Please contact to your administrator.");
    }

    @Test
    void nonAgentUserIsNotAuthorized() {
        when(user.getUserType()).thenReturn(1);
        assertLegacy400(() -> service.login(request("AG1", "secret"), http),
                "Sorry, Your account is not authorized. Please contact to your administrator.");
    }

    @Test
    void redisDownGivesLegacyError547() {
        when(attempts.isLocked(7)).thenThrow(new LoginLockStoreUnavailableException(new RuntimeException()));
        assertLegacy400(() -> service.login(request("AG1", "secret"), http),
                "ERROR:547 Please report to the system admin ");
    }

    @Test
    void missingCompanyMappingIsInvalidUserMapping() {
        when(queries.findCompanyDetails(7)).thenReturn(Optional.empty());
        assertLegacy400(() -> service.login(request("AG1", "secret"), http), "Invalid User Mapping");
    }

    @Test
    void untrustedDeviceWithOtpOnAsksForChannelAndRemembersPendingUser() {
        when(otp.isEnabled()).thenReturn(true);
        when(devices.isTrusted(7, "fp-1")).thenReturn(false);
        when(otp.availableChannels(user)).thenReturn(
                Set.of(new OtpService.AvailableChannel(3, "EMAIL", "aXXX@b.c", null)));
        when(otp.signature(user)).thenReturn("sig");

        LoginResponse response = service.login(request("AG1", "secret"), http);

        assertThat(response.viewForm()).isEqualTo(LoginResponse.OTP_CHANNEL_VIEW);
        assertThat(response.userId()).isEqualTo(7);
        assertThat(response.signature()).isEqualTo("sig");
        assertThat(http.getSession(false).getAttribute(SessionAttributes.OTP_PENDING_USER_ID)).isEqualTo(7);
        assertThat(http.getSession(false).getAttribute(SessionAttributes.LOGGEDIN_USER)).isNull();
    }

    @Test
    void otpOnButNoChannelLogsInDirectly() {
        when(otp.isEnabled()).thenReturn(true);
        when(devices.isTrusted(7, "fp-1")).thenReturn(false);
        when(otp.availableChannels(user)).thenReturn(Set.of());
        assertThat(service.login(request("AG1", "secret"), http).viewForm()).isEqualTo(LoginResponse.DASHBOARD_VIEW);
    }

    @Test
    void trustedDeviceWithOtpOnLogsIn() {
        when(otp.isEnabled()).thenReturn(true);
        when(devices.isTrusted(7, "fp-1")).thenReturn(true);
        assertThat(service.login(request("AG1", "secret"), http).viewForm()).isEqualTo(LoginResponse.DASHBOARD_VIEW);
    }

    private static void assertLegacy400(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String message) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(400))
                .hasMessage(message);
    }
}
