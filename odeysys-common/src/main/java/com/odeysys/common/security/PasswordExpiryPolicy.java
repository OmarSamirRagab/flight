package com.odeysys.common.security;

import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * A password is expired when at least {@code TT_TS_SETTINGS.PASSWORD_EXPIRY} days have passed since it was last
 * changed ({@code LAST_MODIFIED_PASS_TIME}, falling back to {@code LAST_MOD_TIME}). Port of legacy
 * {@code PasswordValidatorService.isExpired}.
 */
@Component
@RequiredArgsConstructor
public class PasswordExpiryPolicy {

    private final SystemSettingService settings;

    public boolean isExpired(User user) {
        LocalDateTime changed = user.getLastModifiedPassTime() != null
                ? user.getLastModifiedPassTime()
                : user.getLastModifiedDate();
        if (changed == null) {
            // Legacy hits a NullPointerException here and the login is refused as "not authorized".
            throw new IllegalStateException("User " + user.getUserId() + " has no password change date");
        }
        long days = ChronoUnit.DAYS.between(changed.toLocalDate(), LocalDate.now());
        return days >= settings.getRequiredInt(SystemSettingService.PASSWORD_EXPIRY);
    }
}
