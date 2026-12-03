package com.odeysys.common.settings.service;

import com.odeysys.common.settings.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** Reads {@code TT_TS_SETTINGS} (ACTION_KEY -> ACTION_VALUE), the runtime switches admins change in the database. */
@Service
@RequiredArgsConstructor
public class SystemSettingService {

    public static final String PASSWORD_EXPIRY = "PASSWORD_EXPIRY";
    public static final String OTP_STATUS = "OTP_STATUS";

    private final SystemSettingRepository repository;

    public Optional<String> getValue(String actionKey) {
        return repository.findValue(actionKey);
    }

    /** Legacy {@code isActionEnabled}: the value is exactly "1". */
    public boolean isActionEnabled(String actionKey) {
        return getValue(actionKey).map("1"::equals).orElse(false);
    }

    public int getRequiredInt(String actionKey) {
        String value = getValue(actionKey)
                .orElseThrow(() -> new IllegalStateException("Missing TT_TS_SETTINGS key " + actionKey));
        return Integer.parseInt(value.trim());
    }
}
