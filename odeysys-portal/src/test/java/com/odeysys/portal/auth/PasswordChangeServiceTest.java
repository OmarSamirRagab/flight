package com.odeysys.portal.auth;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyPlainTextException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.security.password.PasswordHistoryService;
import com.odeysys.common.security.password.PasswordPolicy;
import com.odeysys.common.user.service.UserPasswordService;
import com.odeysys.portal.auth.password.PasswordChangeService;
import com.odeysys.portal.auth.password.PasswordDtos.ChangeExpiredPasswordRequest;
import com.odeysys.portal.auth.password.PasswordDtos.ChangePasswordRequest;
import com.odeysys.portal.auth.session.PortalSessionUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordChangeServiceTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(4);
    private static final String HASH = ENCODER.encode("Old#Pass1");

    private final PasswordPolicy policy = mock(PasswordPolicy.class);
    private final PasswordHistoryService history = mock(PasswordHistoryService.class);
    private final UserPasswordService passwords = mock(UserPasswordService.class);
    private final PasswordChangeService service = new PasswordChangeService(policy, history, passwords, ENCODER);

    private final PortalSessionUser agent = PortalSessionUser.builder().userId(7).products(List.of()).build();

    @BeforeEach
    void setUp() {
        when(passwords.currentHash(7)).thenReturn(HASH);
        when(policy.check(anyString(), any())).thenReturn(Optional.empty());
        when(passwords.changePassword(anyInt(), anyString())).thenReturn(true);
    }

    private static ChangePasswordRequest change(String userId, String oldPassword) {
        return new ChangePasswordRequest(oldPassword, "New#Pass2", userId, "New#Pass2", null, null);
    }

    @Test
    void changesOwnPassword() {
        assertThat(service.changePassword(agent, change("7", "Old#Pass1")).message())
                .isEqualTo("Password changed successfully");
        verify(passwords).changePassword(7, "New#Pass2");
    }

    @Test
    void refusesWithoutLogin() {
        assertThatThrownBy(() -> service.changePassword(null, change("7", "Old#Pass1")))
                .isInstanceOfSatisfying(LegacyPlainTextException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        verify(passwords, never()).changePassword(anyInt(), anyString());
    }

    @Test
    void refusesAnotherUsersId() {
        assertThatThrownBy(() -> service.changePassword(agent, change("8", "Old#Pass1")))
                .isInstanceOf(LegacyPlainTextException.class);
        verify(passwords, never()).currentHash(8);
    }

    @Test
    void wrongOldPasswordIsLegacyMessage() {
        assertThatThrownBy(() -> service.changePassword(agent, change("7", "nope")))
                .isInstanceOf(LegacyApiException.class)
                .hasMessage("Old password is wrong, Please enter correct password");
    }

    @Test
    void reusedPasswordIsRefused() {
        when(history.isReused(7, "New#Pass2")).thenReturn(true);
        assertThatThrownBy(() -> service.changePassword(agent, change("7", "Old#Pass1")))
                .hasMessage("You cannot reuse one of your recent passwords.");
    }

    @Test
    void expiredPasswordChangeNeedsTheLoginThatFoundItExpired() {
        ChangeExpiredPasswordRequest request = new ChangeExpiredPasswordRequest("New#Pass2", "7", null, null, null, null);
        assertThatThrownBy(() -> service.changeExpiredPassword(new MockHttpSession(), request))
                .isInstanceOf(LegacyPlainTextException.class);

        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID, 7);
        assertThat(service.changeExpiredPassword(session, request).message()).isEqualTo("Password changed successfully");
        assertThat(session.getAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID)).isNull();
    }
}
