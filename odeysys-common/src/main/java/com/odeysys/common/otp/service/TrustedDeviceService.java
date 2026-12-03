package com.odeysys.common.otp.service;

import com.odeysys.common.otp.repository.TrustedDeviceRepository.Device;
import com.odeysys.common.otp.repository.TrustedDeviceRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private final TrustedDeviceRepository repository;
    private final SystemSettingService settings;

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
            repository.refresh(existing.get().id(), now, expiresAt);
        } else {
            repository.insert(userId, fingerprint, now, expiresAt);
        }
    }

    /** After too many failed logins the device must pass OTP again. */
    @Transactional
    public void forget(int userId, String fingerprint) {
        if (fingerprint == null) {
            return;
        }
        repository.delete(userId, fingerprint);
    }

    private Optional<Device> latest(int userId, String fingerprint) {
        if (fingerprint == null) {
            return Optional.empty();
        }
        return repository.latest(userId, fingerprint);
    }
}
