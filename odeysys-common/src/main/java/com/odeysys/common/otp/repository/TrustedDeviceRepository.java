package com.odeysys.common.otp.repository;

import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/** Trusted devices ({@code TT_USER_TRUSTED_DEVICES}): browser fingerprints that passed OTP. */
@Repository
@RequiredArgsConstructor
public class TrustedDeviceRepository {

    private final JdbcClient jdbc;

    public record Device(int id, LocalDateTime expiresAt) {
    }

    /** The newest row of the user's fingerprint. */
    public Optional<Device> latest(int userId, String fingerprint) {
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

    public void refresh(int id, LocalDateTime now, LocalDateTime expiresAt) {
        jdbc.sql("UPDATE TT_USER_TRUSTED_DEVICES SET CREATION_TIME = ?, EXPIRATION_TIME = ? WHERE ID = ?")
                .params(Timestamp.valueOf(now), Timestamp.valueOf(expiresAt), id)
                .update();
    }

    public void insert(int userId, String fingerprint, LocalDateTime now, LocalDateTime expiresAt) {
        jdbc.sql("""
                        INSERT INTO TT_USER_TRUSTED_DEVICES (USER_ID, USER_DEVICE_FINGERPRINT, CREATION_TIME, EXPIRATION_TIME)
                        VALUES (?, ?, ?, ?)""")
                .params(userId, fingerprint, Timestamp.valueOf(now), Timestamp.valueOf(expiresAt))
                .update();
    }

    public void delete(int userId, String fingerprint) {
        jdbc.sql("DELETE FROM TT_USER_TRUSTED_DEVICES WHERE USER_ID = ? AND USER_DEVICE_FINGERPRINT = ?")
                .params(userId, fingerprint)
                .update();
    }
}
