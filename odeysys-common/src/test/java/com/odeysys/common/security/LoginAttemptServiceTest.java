package com.odeysys.common.security;

import com.odeysys.common.security.LoginAttemptService.LoginLockStoreUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoginAttemptServiceTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final LoginAttemptService service =
            new LoginAttemptService(redis, new LoginAttemptProperties(5, 30, TimeUnit.MINUTES));

    @Test
    void unlockClearsBothLegacyCounters() {
        service.unlock(7);
        verify(redis).delete(List.of("locked_user:7", "resend_otp_user:7"));
    }

    @Test
    void unlockReportsThatRedisIsDown() {
        when(redis.delete(anyCollection())).thenThrow(new RedisConnectionFailureException("down"));
        assertThatThrownBy(() -> service.unlock(7)).isInstanceOf(LoginLockStoreUnavailableException.class);
    }
}
