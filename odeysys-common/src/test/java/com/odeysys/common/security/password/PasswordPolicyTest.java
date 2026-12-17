package com.odeysys.common.security.password;

import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Same rule order and messages as legacy PasswordValidator.validatePasswordWithVariableLength. */
class PasswordPolicyTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(4);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final PasswordPolicy policy = new PasswordPolicy(settings, ENCODER);

    @BeforeEach
    void setUp() {
        when(settings.getRequiredInt(PasswordPolicy.MIN_LENGTH)).thenReturn(8);
        when(settings.getRequiredInt(PasswordPolicy.MAX_LENGTH)).thenReturn(16);
    }

    @Test
    void acceptsAStrongPassword() {
        assertThat(policy.check("Abcdef1!", null)).isEmpty();
    }

    @Test
    void reportsTheFirstBrokenRule() {
        assertThat(policy.check("Ab1!", null)).contains("Password length must be between 8 and 16");
        assertThat(policy.check("ABCDEFG1!", null)).contains("Password must contain at least one lowercase letter");
        assertThat(policy.check("abcdefg1!", null)).contains("Password must contain at least one uppercase letter");
        assertThat(policy.check("Abcdefgh1", null)).contains("Password must contain at least one special character");
        assertThat(policy.check("Abcdefgh!", null)).contains("Password must contain at least one number");
        assertThat(policy.check("Abc defg1!", null)).contains("Password cannot contain space character");
        assertThat(policy.check("Abcdef1>", null))
                .contains("Password should be combination of english letters, one number and one special character.");
    }

    @Test
    void confirmationIsCheckedRightAfterTheLength() {
        assertThat(policy.check("Ab1!", "other", null)).contains("Password length must be between 8 and 16");
        assertThat(policy.check("Abcdef1!", "Abcdef1?", ENCODER.encode("Abcdef1!")))
                .contains("New password does not match confirmation password.");
        assertThat(policy.check("Abcdef1!", "Abcdef1!", null)).isEmpty();
    }

    @Test
    void refusesTheCurrentPassword() {
        assertThat(policy.check("Abcdef1!", ENCODER.encode("Abcdef1!")))
                .contains("Old password and new password should not be same");
    }
}
