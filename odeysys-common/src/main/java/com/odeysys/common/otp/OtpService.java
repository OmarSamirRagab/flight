package com.odeysys.common.otp;

import com.odeysys.common.messaging.NdcMessagingClient;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.settings.SystemSettingService;
import com.odeysys.common.user.entity.User;
import com.odeysys.common.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * One-time-password login step, shared by portal and admin. Port of legacy {@code OtpService},
 * {@code OtpProviderService} and {@code SendOtpService}: same tables, {@code TT_TS_SETTINGS} keys, limits and
 * messages. Every message that starts with "ERROR" (or contains "Exceeded") is shown to the user by the frontend.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OtpService {

    static final String OTP_STATUS = "OTP_STATUS";
    static final String OTP_LENGTH = "OTP_LENGTH";
    static final String OTP_VALIDATION_TIME = "OTP_VALIDATION_TIME";
    static final String OTP_MAX_RESENDS = "OTP_MAX_RESENDS";
    static final String OTP_MAX_ATTEMPTS = "OTP_MAX_ATTEMPTS";
    static final String OTP_LOCK_TIME = "OTP_LOCK_TIME";
    static final String EMAIL_SUBJECT = "Login OTP - NDC Wonder Travel";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final UserOtpRepository userOtpRepository;
    private final TrustedDeviceService trustedDevices;
    private final LoginAttemptService loginAttempts;
    private final SystemSettingService settings;
    private final NdcMessagingClient messaging;
    private final JdbcClient jdbc;

    // ---------------------------------------------------------------- settings

    public boolean isEnabled() {
        return settings.getValue(OTP_STATUS).map("1"::equals).orElse(false);
    }

    public int otpLength() {
        return settings.getRequiredInt(OTP_LENGTH);
    }

    public int maxResends() {
        return settings.getRequiredInt(OTP_MAX_RESENDS);
    }

    // ---------------------------------------------------------------- login step 1: which channels

    /** One OTP channel offered to the user; same JSON as legacy {@code AvailableChannelsDTO} (nulls included). */
    public record AvailableChannel(Integer channelID, String channelName, String hint, String iconClass) {
    }

    /**
     * Channels the user may receive the OTP on: active channels allowed for the country of the user's phone code
     * (legacy {@code getAllAvailableChannelsV2}). The hint is the masked e-mail or phone number.
     */
    public Set<AvailableChannel> availableChannels(User user) {
        String phoneCode = user.getMobileNo() == null ? "" : user.getMobileNo().split("-")[0];
        Integer countryId = jdbc.sql("SELECT COUNTRY_ID FROM TT_COUNTRY WHERE PHONE_CODE = ? LIMIT 1")
                .param(phoneCode)
                .query(Integer.class)
                .optional().orElse(null);
        List<Integer> channelIds = jdbc.sql("""
                        SELECT Id FROM MESSAGING_SERVICE_CHANNELS
                        WHERE HAS_ALLOWED_COUNTRIES = 0 AND HAS_BLOCKED_COUNTRIES = 0 AND IS_ACTIVE = 1
                        UNION
                        SELECT MSC.Id FROM MESSAGING_SERVICE_CHANNELS MSC
                        INNER JOIN MESSAGING_SERVICE_CHANNELS_COUNTRIES MSCC
                                ON MSC.Id = MSCC.CHANNEL_ID AND MSC.HAS_ALLOWED_COUNTRIES = 1
                        WHERE MSC.IS_ACTIVE = 1 AND MSCC.COUNTRY_ID = ?
                        UNION
                        SELECT MSC.Id FROM MESSAGING_SERVICE_CHANNELS MSC
                        INNER JOIN MESSAGING_SERVICE_CHANNELS_COUNTRIES MSCC
                                ON MSC.Id = MSCC.CHANNEL_ID AND MSC.HAS_BLOCKED_COUNTRIES = 1
                        WHERE MSC.IS_ACTIVE = 1
                          AND MSC.Id NOT IN (SELECT a.CHANNEL_ID FROM MESSAGING_SERVICE_CHANNELS_COUNTRIES a
                                             WHERE a.COUNTRY_ID = ?)""")
                .params(countryId, countryId)
                .query(Integer.class)
                .list();
        return channelIds.stream()
                .sorted(Comparator.nullsLast(Comparator.naturalOrder()))
                .map(id -> {
                    String name = OtpChannel.fromCode(id).map(Enum::name).orElse(null);
                    String hint = OtpChannel.EMAIL.name().equalsIgnoreCase(name)
                            ? ContactFormats.maskEmail(user.getEmail())
                            : ContactFormats.maskPhoneNumber(user.getMobileNo());
                    return new AvailableChannel(id, name, hint, null);
                })
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Legacy request "signature": MD5 hex of lower-case {@code userId + userAlias + userType}. It is predictable, so
     * it is not a secret; the portal additionally binds the OTP step to the session that passed the password.
     */
    public String signature(User user) {
        String input = (user.getUserId() + user.getUserAlias() + user.getUserType()).toLowerCase();
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- login step 2: send

    /**
     * Sends a fresh OTP (legacy {@code preSendOtpV2}). Returns the legacy result message: "OTP sent successfully."
     * or a message starting with "ERROR" / containing "Exceeded" that the caller turns into a 400.
     */
    @Transactional
    public String send(int userId, String signature, int channelCode) {
        Optional<User> found = userRepository.findById(userId);
        if (found.isEmpty() || signature == null || !signature.equals(signature(found.get()))) {
            return "ERROR 1401: Invalid credentials";
        }
        User user = found.get();
        if (loginAttempts.isLocked(userId)) {
            return "ERROR 1402: Contact With Support";
        }
        UserOtp otp = requireOtpRow(userId);
        LocalDateTime now = LocalDateTime.now();

        if (otp.isLockedAt(now)) {
            return "ERROR: You exceeded OTP attempts, you are locked out. Try again later after "
                    + timeLeft(now, otp.getLockedExpireTime()) + ".";
        }
        if (otp.getLockedExpireTime() != null) {
            // An expired lock: start over.
            otp.reset();
            otp.status(UserOtp.STATUS_PENDING);
        }
        if (otp.resendCount() >= maxResends()) {
            otp.lockUntil(now.plusMinutes(lockMinutes()));
            userOtpRepository.save(otp);
            return "ERROR: You exceeded OTP Resends, you are locked out try again later After "
                    + timeLeft(now, otp.getLockedExpireTime()) + " min.";
        }

        String code = newCode(otp, now);
        otp.status(UserOtp.STATUS_PENDING);

        Optional<OtpChannel> channel = OtpChannel.fromCode(channelCode);
        String recipient;
        if (channel.isPresent() && channel.get().isPhone()) {
            if (!ContactFormats.isValidMobileNumber(user.getMobileNo())) {
                return "ERROR : Invalid phone number format. Please update your phone number correctly.";
            }
            recipient = user.getMobileNo().replace("-", "");
        } else if (channel.isPresent() && channel.get() == OtpChannel.EMAIL) {
            if (!ContactFormats.isValidEmail(user.getEmail())) {
                return "ERROR 1403: Invalid Email";
            }
            recipient = user.getEmail();
        } else {
            return "ERROR: Invalid OTP channel";
        }

        if (!deliver(userId, recipient, code, channelCode)) {
            return "ERROR: Failed to send OTP via  NdcMessaging Service";
        }
        otp.countSend();
        userOtpRepository.save(otp);
        return "OTP sent successfully.";
    }

    // ---------------------------------------------------------------- login step 3: verify

    /** Result of a verification; on failure the frontend shows the locked / resend-exceeded state. */
    public record VerifyResult(boolean success, boolean locked, boolean resendExceeded) {
    }

    /** Legacy {@code verifyOtpV2}: on success the device becomes trusted. */
    @Transactional
    public VerifyResult verify(int userId, String code, String fingerprint) {
        UserOtp otp = requireOtpRow(userId);
        LocalDateTime now = LocalDateTime.now();
        if (otp.isLockedAt(now)) {
            return new VerifyResult(false, true, true);
        }
        boolean matches = otp.getOtpCode() != null && otp.getOtpCode().equals(code)
                && otp.getOtpExpiredTime() != null && !now.isAfter(otp.getOtpExpiredTime());
        if (matches) {
            otp.reset();
            otp.status(UserOtp.STATUS_AUTHENTICATED);
            userOtpRepository.save(otp);
            trustedDevices.trust(userId, fingerprint);
            return new VerifyResult(true, false, false);
        }
        otp.countFailedAttempt();
        if (otp.attempts() >= settings.getRequiredInt(OTP_MAX_ATTEMPTS)) {
            otp.lockUntil(now.plusMinutes(lockMinutes()));
        }
        userOtpRepository.save(otp);
        boolean locked = Integer.valueOf(UserOtp.STATUS_LOCKED_OUT).equals(otp.getStatus());
        return new VerifyResult(false, locked, locked || otp.resendCount() > maxResends());
    }

    // ---------------------------------------------------------------- resend

    /** Result of a resend; {@code sent=false} with neither flag set means delivery failed (legacy answers 400). */
    public record ResendResult(boolean sent, boolean locked, boolean resendExceeded) {
    }

    /** Legacy {@code resendOTPV2} (application service + domain service). */
    @Transactional
    public ResendResult resend(int userId, int channelCode) {
        UserOtp otp = requireOtpRow(userId);
        LocalDateTime now = LocalDateTime.now();
        boolean locked = otp.isLockedAt(now);
        boolean exceeded = otp.resendCount() >= maxResends();
        if (exceeded) {
            otp.lockUntil(now.plusMinutes(lockMinutes()));
            userOtpRepository.save(otp);
        }
        if (locked || exceeded) {
            return new ResendResult(false, locked, true);
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("User " + userId + " not found"));
        OtpChannel channel = OtpChannel.fromCode(channelCode)
                .filter(c -> c.isPhone() || c == OtpChannel.EMAIL)
                .orElseThrow(() -> new IllegalArgumentException("Invalid OTP channel"));
        String code = newCode(otp, now);
        String recipient;
        if (channel.isPhone()) {
            recipient = user.getMobileNo() == null ? null : user.getMobileNo().replace("-", "");
        } else if (ContactFormats.isValidEmail(user.getEmail())) {
            recipient = user.getEmail();
        } else {
            return new ResendResult(false, false, false);
        }
        if (!deliver(userId, recipient, code, channelCode)) {
            return new ResendResult(false, false, false);
        }
        otp.countSend();
        if (otp.resendCount() > maxResends()) {
            otp.lockUntil(now.plusMinutes(lockMinutes()));
        }
        userOtpRepository.save(otp);
        boolean nowLocked = Integer.valueOf(UserOtp.STATUS_LOCKED_OUT).equals(otp.getStatus());
        return new ResendResult(true, nowLocked, nowLocked || otp.resendCount() > maxResends());
    }

    // ---------------------------------------------------------------- helpers

    private UserOtp requireOtpRow(int userId) {
        return userOtpRepository.findByUserId(userId)
                .orElseThrow(() -> new IllegalStateException("User OTP record not found!"));
    }

    private int lockMinutes() {
        return settings.getRequiredInt(OTP_LOCK_TIME);
    }

    /** Same range as legacy: OTP_LENGTH digits, never starting with 0. */
    private String newCode(UserOtp otp, LocalDateTime now) {
        int length = otpLength();
        int min = (int) Math.pow(10, length - 1);
        int max = (int) Math.pow(10, length);
        String code = String.valueOf(RANDOM.nextInt(max - (min + 1)) + min);
        otp.newCode(code, now, now.plusMinutes(settings.getRequiredInt(OTP_VALIDATION_TIME)));
        return code;
    }

    /**
     * Sends through NDC Messaging. The channel's {@code NDC_MESSAGING_ID} decides the message type, as in legacy
     * {@code SendOtpService}; the attempt is logged in {@code MESSAGING_SERVICE_PROVIDER_LOGGING}.
     */
    private boolean deliver(int userId, String recipient, String code, int channelCode) {
        Integer ndcMessagingId = jdbc.sql("SELECT NDC_MESSAGING_ID FROM MESSAGING_SERVICE_CHANNELS WHERE Id = ?")
                .param(channelCode)
                .query(Integer.class)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported channel ID: " + channelCode));

        NdcMessagingClient.Result result;
        if (ndcMessagingId == OtpChannel.EMAIL.code()) {
            result = messaging.send(NdcMessagingClient.Request.email(ndcMessagingId, recipient,
                    emailContent(code), EMAIL_SUBJECT));
        } else if (ndcMessagingId == OtpChannel.SMS.code() || ndcMessagingId == OtpChannel.WHATSAPP.code()) {
            // SMS/WhatsApp carry only the code; the messaging service wraps it in its standard text.
            result = messaging.send(NdcMessagingClient.Request.sms(ndcMessagingId, recipient, code));
        } else {
            result = new NdcMessagingClient.Result(false, null);
        }
        logDelivery(userId, code, channelCode, result);
        return result.sent();
    }

    private String emailContent(String code) {
        String nl = System.lineSeparator();
        return "Thank you for using our service. As part of our security measures, we require you to enter the "
                + "following One-Time Password (OTP) to complete your action: " + nl
                + "Your OTP: " + code + nl
                + "Please enter this OTP on our platform within the next "
                + settings.getValue(OTP_VALIDATION_TIME).orElse("") + " minutes. If you did not request this OTP, "
                + "please ignore this email." + nl
                + "Thanks" + nl
                + "Wonder Travel";
    }

    /** Best effort, like legacy. */
    private void logDelivery(int userId, String code, int channelCode, NdcMessagingClient.Result result) {
        try {
            String error = result.errorMessage();
            if (error != null && error.length() > 500) {
                error = error.substring(0, 500);
            }
            jdbc.sql("""
                            INSERT INTO MESSAGING_SERVICE_PROVIDER_LOGGING
                                (USER_ID, OTP_CODE, CHANNEL_ID, STATUS, ERROR_MSG, CREATION_TIME)
                            VALUES (?, ?, ?, ?, ?, ?)""")
                    .params(userId, code, channelCode, result.sent() ? 1 : 0, result.sent() ? null : error,
                            Timestamp.valueOf(LocalDateTime.now()))
                    .update();
        } catch (RuntimeException e) {
            log.error("[OtpService][logDelivery] could not log OTP delivery for user {}", userId, e);
        }
    }

    /** "4 min 12 sec" as legacy formats the remaining lock time. */
    private static String timeLeft(LocalDateTime now, LocalDateTime until) {
        Duration left = Duration.between(now, until);
        long minutes = left.toMinutes();
        long seconds = left.minusMinutes(minutes).getSeconds();
        StringBuilder text = new StringBuilder();
        if (minutes > 0) {
            text.append(minutes).append(" min");
        }
        if (seconds > 0) {
            if (!text.isEmpty()) {
                text.append(' ');
            }
            text.append(seconds).append(" sec");
        }
        return text.toString();
    }
}
