package com.odeysys.admin.auth.service;

import com.odeysys.admin.auth.dto.ChangePasswordRequest;
import com.odeysys.admin.auth.dto.ExpiredPasswordRequest;
import com.odeysys.admin.auth.dto.MessageResponse;
import com.odeysys.admin.auth.dto.ResetLinkRequest;
import com.odeysys.admin.auth.dto.ResetLinkResponse;
import com.odeysys.admin.auth.dto.ResetPasswordRequest;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.repository.AdminPasswordRepository;
import com.odeysys.admin.auth.repository.AdminPasswordRepository.Account;
import com.odeysys.admin.auth.repository.AdminPasswordRepository.Link;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.UnauthorizedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.security.password.PasswordHistoryService;
import com.odeysys.common.security.password.PasswordPolicy;
import com.odeysys.common.security.password.PasswordSettings;
import com.odeysys.common.user.service.UserPasswordService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Admin password flows, ported from legacy {@code ChangePwdControllerV2}, {@code ChangeExpiredPasswordController}
 * and the recovery endpoints of {@code LoginControllerV2} ({@code LoginApplicationServiceImpl}). Same rules, order of
 * checks and messages. Fixed against legacy:
 * <ul>
 *   <li>change-password acts only on the logged-in user (legacy trusted the {@code userId} of the body);</li>
 *   <li>the expired-password change acts only on the user whose login just answered "password expired" (legacy
 *       kept that plaintext password in the session);</li>
 *   <li>the reset link and e-mail images use the configured admin frontend URL, not the Referer header;</li>
 *   <li>a reset checks the link before the password rules, and closes every open link of the user.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminPasswordService {

    static final String CHANGED = "Password changed successfully";
    static final String CHANGE_FAILED_PREFIX = "Password change was not successful: ";
    static final String OLD_PASSWORD_NULL = "Old password is null";
    static final String OLD_PASSWORD_WRONG = "Old password is wrong, Please enter correct password";
    static final String CHANGE_REUSED = "You cannot reuse one of your recent passwords";
    static final String TRY_AGAIN = "Please try again";
    static final String EXPIRED_REUSED = "The new password must be different from your recently used passwords.";
    static final String UNEXPECTED = "An unexpected error occurred. Please contact the administrator.";

    static final String WRONG_DETAILS = "Wrong Details, please re-enter to continue.";
    static final String MAIL_NOT_SENT = "Mail not send.";
    static final String LINK_NOT_VALID = "Link is not valid.";
    static final String LINK_EXPIRED_OR_NOT_VALID = "Link has been expired or not valid.";
    static final String LINK_OK = "OK";
    static final String RESET_DONE = "Password Reset successfully";
    static final String RESET_REUSED = "You cannot reuse one of your recent passwords.";
    static final String RESET_ERROR = "Error";

    /** Legacy {@code posObjectId} of a super admin (user type 1): stored as the link's agency and in the e-mail. */
    static final String SUPER_ADMIN_ORGANIZATION = "admin";
    static final int EMAIL_OPERATION_FORGOT_PASSWORD = 21;
    private static final int TYPE_SUPER_ADMIN = 1;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AdminPasswordRepository repository;
    private final PasswordPolicy passwordPolicy;
    private final PasswordHistoryService passwordHistory;
    private final UserPasswordService userPasswords;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptService loginAttempts;
    private final MailService mail;
    private final AdminProperties properties;

    /** A refused reset: legacy answered 400 with {@code {"message": ...}} (not the error body). */
    public static class ResetRefusedException extends RuntimeException {
        public ResetRefusedException(String message) {
            super(message);
        }
    }

    // ---------------------------------------------------------------- POST /Admin2/changePassword/

    /** On success the session ends, as in legacy (the user logs in again with the new password). */
    public MessageResponse changePassword(AdminSessionUser user, ChangePasswordRequest request, HttpSession session) {
        if (!request.userId().trim().equals(String.valueOf(user.getUserId()))) {
            throw changeFailed(TRY_AGAIN);
        }
        int userId = user.getUserId();
        String currentHash = userPasswords.currentHash(userId);
        if (currentHash == null) {
            throw changeFailed(OLD_PASSWORD_NULL);
        }
        if (!passwordEncoder.matches(request.oldPassword(), currentHash.trim())) {
            throw changeFailed(OLD_PASSWORD_WRONG);
        }
        passwordPolicy.check(request.newPassword(), request.confirmPassword(), currentHash).ifPresent(problem -> {
            throw changeFailed(problem);
        });
        if (passwordHistory.isReused(userId, request.newPassword())) {
            throw changeFailed(CHANGE_REUSED);
        }
        if (!userPasswords.changePassword(userId, request.newPassword())) {
            throw changeFailed(TRY_AGAIN);
        }
        if (session != null) {
            session.invalidate();
        }
        return new MessageResponse(CHANGED);
    }

    private static BadRequestException changeFailed(String problem) {
        return new BadRequestException(CHANGE_FAILED_PREFIX + problem);
    }

    // ---------------------------------------------------------------- POST /Admin2/expirePassword

    public MessageResponse changeExpiredPassword(HttpSession session, ExpiredPasswordRequest request) {
        Object pending = session == null ? null : session.getAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID);
        if (!(pending instanceof Integer userId)) {
            // Legacy failed with a 500 when the session had no expired login.
            throw new UnauthorizedException(TRY_AGAIN);
        }
        String currentHash = userPasswords.currentHash(userId);
        // Legacy set the confirmation to the new password on this path.
        passwordPolicy.check(request.newPassword(), currentHash).ifPresent(problem -> {
            throw new BadRequestException(problem);
        });
        if (passwordHistory.isReused(userId, request.newPassword())) {
            throw new BadRequestException(EXPIRED_REUSED);
        }
        if (!userPasswords.changePassword(userId, request.newPassword())) {
            throw new BadRequestException(UNEXPECTED);
        }
        session.removeAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID);
        return new MessageResponse(CHANGED);
    }

    // ---------------------------------------------------------------- GET /Admin2/checkCredentials

    /** Mails a reset link; legacy answered 200 with no body. */
    public void sendResetLink(String userName) {
        Account account = repository.findAccount(userName)
                .filter(a -> a.userStatus() == 1)
                .orElseThrow(() -> new BadRequestException(WRONG_DETAILS));
        String organizationId = account.userType() == TYPE_SUPER_ADMIN
                ? SUPER_ADMIN_ORGANIZATION
                : repository.findOrganizationId(account.userId()).orElse(null);

        Optional<Link> open = repository.latestOpenLink(account.userId());
        if (open.isEmpty()) {
            String token = new BigInteger(130, RANDOM).toString(32);
            String link = resetLink(account.userId(), token);
            if (!sendResetMail(account, organizationId, link)) {
                throw LegacyApiException.serverError(MAIL_NOT_SENT);
            }
            repository.insertLink(organizationId, account.userId(), token, link);
        } else {
            Link existing = open.get();
            if (existing.attempts() > loginAttempts.maxAttempts()
                    || !sendResetMail(account, organizationId, resetLink(account.userId(), existing.token()))) {
                throw LegacyApiException.serverError(MAIL_NOT_SENT);
            }
            repository.incrementLinkAttempts(existing.id(), account.userId());
        }
    }

    /** Same format as legacy: {@code <frontend>/auth/reset?uid=<Base64 user id>&token=<token>}. */
    private String resetLink(int userId, String token) {
        return properties.frontendUrl() + "/auth/reset?uid=" + encode(String.valueOf(userId)) + "&token=" + token;
    }

    private boolean sendResetMail(Account account, String organizationId, String link) {
        boolean hasAlias = account.userAlias() != null && !account.userAlias().isEmpty();
        String to = hasAlias ? account.email() : "";
        String userName = hasAlias
                ? account.firstName() + " " + (account.lastName() != null ? account.lastName() : "")
                : "";
        String organizationName = repository.findOrganizationName(organizationId);
        String subject = "Forgot Password " + organizationName;
        LocalDateTime now = LocalDateTime.now();
        String assets = properties.frontendUrl() + "/static/images/";
        Map<String, String> values = new LinkedHashMap<>();
        values.put("xxxCreationDate", now.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
        values.put("xxxCreationDay", now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
        values.put("xxxCurrentYear", String.valueOf(now.getYear()));
        values.put("xxxAccountName", "Organization Name:" + organizationName);
        values.put("xxxContactPersonName", userName);
        values.put("xxxPasswordResetLink", link);
        values.put("xxxContactNo", properties.mail().adminContactNo());
        values.put("xxxContactEmailId", properties.mail().adminContactEmail());
        values.put("xxxagencyxxx", organizationId);
        values.put("xxxDashboardLogoImg", assets + "dashboard_logo.jpg");
        values.put("xxxShadowImg", assets + "shadow.jpg");
        values.put("xximage06xx", assets + "image_01.jpg");
        values.put("xxxMailImg", assets + "mail.png");
        values.put("xxxPhoneImg", assets + "phn.png");
        try {
            String body = mail.render("mail/adminChangeForgetPassword.html", values);
            long notificationId = mail.record(new MailService.Notification(subject, to,
                    properties.mail().fromAddress(), body, MailService.STATUS_SENT, organizationId,
                    EMAIL_OPERATION_FORGOT_PASSWORD));
            boolean sent = mail.sendHtml(subject, body, List.of(to));
            mail.markSent(notificationId, sent);
            return sent;
        } catch (RuntimeException e) {
            // Legacy: any failure here means "not sent".
            log.error("[AdminPasswordService][sendResetMail] user {}", account.userId(), e);
            return false;
        }
    }

    // ---------------------------------------------------------------- POST /Admin2/resetPassword

    /** Checks the link the user clicked; always 200, the outcome is in {@code message}. */
    public ResetLinkResponse checkLink(ResetLinkRequest request) {
        if (isBlank(request.uid()) || isBlank(request.token())) {
            return ResetLinkResponse.failed(LINK_NOT_VALID);
        }
        Integer userId = decodeUserId(request.uid());
        if (userId == null || userId == 0) {
            return ResetLinkResponse.failed(LINK_NOT_VALID);
        }
        if (repository.findOpenLink(userId, request.token()).isEmpty()) {
            return ResetLinkResponse.failed(LINK_EXPIRED_OR_NOT_VALID);
        }
        return new ResetLinkResponse(request.token(), String.valueOf(userId), LINK_OK);
    }

    // ---------------------------------------------------------------- POST /Admin2/resetPasswordDetails

    @Transactional
    public MessageResponse resetPassword(ResetPasswordRequest request) {
        String decoded = decode(request.userEncId());
        if (decoded == null || decoded.isEmpty()) {
            throw new ResetRefusedException(LINK_NOT_VALID);
        }
        Integer userId = parseUserId(decoded);
        // The link is checked first: the password rules are only answered to the holder of a valid link.
        if (userId == null || isBlank(request.token()) || repository.findOpenLink(userId, request.token()).isEmpty()) {
            throw new ResetRefusedException(RESET_ERROR);
        }
        String currentHash = userPasswords.currentHash(userId);
        if (currentHash == null) {
            throw new ResetRefusedException(RESET_ERROR);
        }
        passwordPolicy.check(request.newPassword(), request.confNewPassword(), currentHash).ifPresent(problem -> {
            throw new ResetRefusedException(problem);
        });
        if (passwordHistory.isReused(userId, request.newPassword())) {
            throw new ResetRefusedException(RESET_REUSED);
        }
        if (!userPasswords.changePassword(userId, request.newPassword())) {
            throw new ResetRefusedException(RESET_ERROR);
        }
        repository.closeOpenLinks(userId);
        return new MessageResponse(RESET_DONE);
    }

    // ---------------------------------------------------------------- GET /settings/password

    public PasswordSettings settings() {
        PasswordPolicy.Lengths lengths = passwordPolicy.lengths();
        return new PasswordSettings(lengths.minLength(), lengths.maxLength());
    }

    // ---------------------------------------------------------------- helpers

    private static Integer decodeUserId(String encoded) {
        String decoded = decode(encoded);
        return decoded == null ? null : parseUserId(decoded);
    }

    private static Integer parseUserId(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String encode(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    /** Lenient like legacy commons-codec: characters outside the Base64 alphabet are skipped. */
    private static String decode(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        try {
            return new String(Base64.getMimeDecoder().decode(value), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isEmpty();
    }
}
