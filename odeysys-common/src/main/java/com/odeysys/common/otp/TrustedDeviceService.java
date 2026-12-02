package com.odeysys.common.otp;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.common.settings.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Devices (browser fingerprints) that passed OTP and skip it until {@code EXPIRATION_TIME}
 * ({@code TT_USER_TRUSTED_DEVICES}). Port of legacy {@code UserTrustedDevicesService}; the trust window is
 * {@code TT_TS_SETTINGS.FINGERPRINT_VALIDATION_TIME} minutes.
 */
@Service
@RequiredArgsConstructor
public class TrustedDeviceService {

    static final String FINGERPRINT_VALIDATION_TIME = "FINGERPRINT_VALIDATION_TIME";

    private final JdbcClient jdbc;
    private final SystemSettingService settings;

    private record Device(int id, LocalDateTime expiresAt) {
    }

    public boolean isTrusted(int userId, String fingerprint) {
        return latest(userId, fingerprint)
                .map(device -> device.expiresAt() != null && LocalDateTime.now().isBefore(device.expiresAt()))
                .orElse(false);
    }

    /** After a successful OTP: trust the device for another window (insert, or refresh the latest row). */
    @Transactional
    public void trust(int userId, String fingerprint) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusMinutes(settings.getRequiredInt(FINGERPRINT_VALIDATION_TIME));
        Optional<Device> existing = latest(userId, fingerprint);
        if (existing.isPresent()) {
            jdbc.sql("UPDATE TT_USER_TRUSTED_DEVICES SET CREATION_TIME = ?, EXPIRATION_TIME = ? WHERE ID = ?")
                    .params(Timestamp.valueOf(now), Timestamp.valueOf(expiresAt), existing.get().id())
                    .update();
        } else {
            jdbc.sql("""
                            INSERT INTO TT_USER_TRUSTED_DEVICES (USER_ID, USER_DEVICE_FINGERPRINT, CREATION_TIME, EXPIRATION_TIME)
                            VALUES (?, ?, ?, ?)""")
                    .params(userId, fingerprint, Timestamp.valueOf(now), Timestamp.valueOf(expiresAt))
                    .update();
        }
    }

    /** After too many failed logins the device must pass OTP again. */
    @Transactional
    public void forget(int userId, String fingerprint) {
        if (fingerprint == null) {
            return;
        }
        jdbc.sql("DELETE FROM TT_USER_TRUSTED_DEVICES WHERE USER_ID = ? AND USER_DEVICE_FINGERPRINT = ?")
                .params(userId, fingerprint)
                .update();
    }

    private Optional<Device> latest(int userId, String fingerprint) {
        if (fingerprint == null) {
            return Optional.empty();
        }
        return jdbc.sql("""
                        SELECT ID, EXPIRATION_TIME FROM TT_USER_TRUSTED_DEVICES
                        WHERE USER_ID = ? AND USER_DEVICE_FINGERPRINT = ?
                        ORDER BY CREATION_TIME DESC LIMIT 1""")
                .params(userId, fingerprint)
                .query((rs, i) -> {
                    Timestamp expiry = JdbcTimes.timestamp(rs, 2);
                    return new Device(rs.getInt(1), expiry == null ? null : expiry.toLocalDateTime());
                })
                .optional();
    }
}
