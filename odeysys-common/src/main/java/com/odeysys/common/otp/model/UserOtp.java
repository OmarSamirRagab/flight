package com.odeysys.common.otp.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A user's OTP state ({@code TT_USER_OTP}, one row per user). Legacy {@code UserOtpModel}; the row must already
 * exist, legacy never creates it during login.
 */
@Entity
@Table(name = "TT_USER_OTP")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserOtp {

    public static final int STATUS_PENDING = 1;
    public static final int STATUS_AUTHENTICATED = 2;
    public static final int STATUS_LOCKED_OUT = 3;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ID")
    private Integer id;

    @Column(name = "USER_ID", nullable = false)
    private Integer userId;

    @Column(name = "OTP_CODE", length = 45)
    private String otpCode;

    @Column(name = "LAST_SENT_TIME")
    private LocalDateTime lastSentTime;

    @Column(name = "OTP_EXPIRED_TIME")
    private LocalDateTime otpExpiredTime;

    @Column(name = "STATUS")
    private Integer status;

    @Column(name = "OTP_ATTEMPTS", nullable = false)
    private Integer otpAttempts = 0;

    @Column(name = "OTP_RESEND_COUNT", nullable = false)
    private Integer otpResendCount = 0;

    @Column(name = "LOCKED_EXPIRE_TIME")
    private LocalDateTime lockedExpireTime;

    public int attempts() {
        return otpAttempts == null ? 0 : otpAttempts;
    }

    public int resendCount() {
        return otpResendCount == null ? 0 : otpResendCount;
    }

    public boolean isLockedAt(LocalDateTime now) {
        return lockedExpireTime != null && now.isBefore(lockedExpireTime);
    }

    public void reset() {
        otpAttempts = 0;
        otpResendCount = 0;
        lockedExpireTime = null;
    }

    public void newCode(String code, LocalDateTime now, LocalDateTime expiresAt) {
        otpCode = code;
        lastSentTime = now;
        otpExpiredTime = expiresAt;
    }

    public void lockUntil(LocalDateTime until) {
        lockedExpireTime = until;
        status = STATUS_LOCKED_OUT;
    }

    public void status(int newStatus) {
        status = newStatus;
    }

    public void countFailedAttempt() {
        otpAttempts = attempts() + 1;
    }

    public void countSend() {
        otpResendCount = resendCount() + 1;
    }
}
