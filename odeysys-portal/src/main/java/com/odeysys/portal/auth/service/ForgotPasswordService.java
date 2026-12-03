package com.odeysys.portal.auth.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.security.password.PasswordHistoryService;
import com.odeysys.common.security.password.PasswordPolicy;
import com.odeysys.common.user.service.UserPasswordService;
import com.odeysys.portal.auth.dto.ChangePasswordRequest;
import com.odeysys.portal.auth.dto.ForgetPasswordRequest;
import com.odeysys.portal.auth.dto.ForgetPasswordResponse;
import com.odeysys.portal.auth.dto.MessageResponse;
import com.odeysys.portal.auth.dto.ResetPasswordResponse;
import com.odeysys.portal.auth.repository.AgentLoginRepository;
import com.odeysys.portal.auth.repository.ForgotPasswordRepository;
import com.odeysys.portal.auth.repository.ForgotPasswordRepository.Account;
import com.odeysys.portal.auth.repository.ForgotPasswordRepository.Link;
import com.odeysys.portal.config.PortalProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import java.util.Objects;
import java.util.Optional;

/**
 * Forgot / reset password for agents. Port of legacy {@code LoginUserService.checkCredentials},
 * {@code LoginApplicationServiceImpl.resetPasswordLogic} and {@code resetPasswordDetails}: same tables
 * ({@code TT_TS_FORGOT_PASSWORD_LINK}), link format, token format, 2-day expiry and messages. Fixed against legacy:
 * the user lookup is parameterised (legacy concatenated the alias into HQL), the reset token is checked before
 * anything about the account is evaluated, the link host is configured instead of taken from the Referer header,
 * and a successful reset closes every open link of the user.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForgotPasswordService {

    static final String LINK_SENT = "Password reset link has been sent to your registered email.";
    static final String WRONG_DETAILS = "Wrong Details, please re-enter to continue.";
    static final String MAIL_NOT_SENT = "Mail not send.";
    static final String LINK_NOT_VALID = "Link is not valid.";
    static final String LINK_EXPIRED_OR_NOT_VALID = "Link has been expired or not valid.";
    static final String LINK_EXPIRED = "Link has expired or is not valid.";
    static final String PASSWORD_REUSED = "You cannot reuse one of your recent passwords.";
    static final String RESET_DONE = "Password has been reset successfully.";
    static final String RESET_FAILED = "Password reset failed.";
    static final int EMAIL_OPERATION_FORGOT_PASSWORD = 21;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ForgotPasswordRepository repository;
    private final AgentLoginRepository agentQueries;
    private final MailService mail;
    private final LoginAttemptService loginAttempts;
    private final PasswordPolicy passwordPolicy;
    private final PasswordHistoryService passwordHistory;
    private final UserPasswordService userPasswords;
    private final PortalProperties properties;

    // ---------------------------------------------------------------- GET /v2/auth/checkCredentials

    public MessageResponse sendResetLink(String agencyCode, String email) {
        String upperAgency = agencyCode.toUpperCase();
        Account account = findResettableAccount(agencyCode + ":" + email, upperAgency)
                .orElseThrow(() -> LegacyApiException.badRequest(WRONG_DETAILS));

        Optional<Link> open = repository.latestOpenLink(account.userId());
        if (open.isEmpty()) {
            String token = new BigInteger(130, RANDOM).toString(32);
            String link = resetLink(upperAgency, account.userId(), token);
            if (!sendResetMail(account, upperAgency, link)) {
                throw LegacyApiException.serverError(MAIL_NOT_SENT);
            }
            repository.insertLink(upperAgency, account.userId(), token, link);
        } else {
            Link existing = open.get();
            if (existing.attempts() > loginAttempts.maxAttempts()
                    || !sendResetMail(account, upperAgency, resetLink(upperAgency, account.userId(), existing.token()))) {
                throw LegacyApiException.serverError(MAIL_NOT_SENT);
            }
            repository.incrementLinkAttempts(existing.id(), account.userId());
        }
        return new MessageResponse(LINK_SENT);
    }

    /** Legacy {@code validateForgotCredentials}: agent of an active, approved agency whose code matches. */
    private Optional<Account> findResettableAccount(String alias, String upperAgency) {
        List<Account> accounts = repository.findAccountsByAlias(alias);
        if (accounts.size() != 1) {
            return Optional.empty();
        }
        Account account = accounts.get(0);
        boolean agencyOk = agentQueries.findOrganizationOfUser(account.userId())
                .filter(org -> upperAgency.equals(org.organizationId()))
                .filter(org -> Objects.equals(org.status(), 1) && Objects.equals(org.approvalStatus(), 1))
                .isPresent();
        boolean userOk = account.disableSignIn() != 0 && account.userStatus() != 0 && account.userType() == 3;
        return agencyOk && userOk ? Optional.of(account) : Optional.empty();
    }

    /** Same format as legacy: Base64 (standard, padded, not URL-encoded) agency code and user id. */
    private String resetLink(String upperAgency, int userId, String token) {
        return properties.frontendUrl() + "/auth/reset?agencyCode=" + encode(upperAgency)
                + "&uid=" + encode(String.valueOf(userId)) + "&token=" + token;
    }

    private boolean sendResetMail(Account account, String upperAgency, String link) {
        String to = account.userAlias().contains(":")
                ? account.userAlias().substring(account.userAlias().indexOf(':') + 1).trim()
                : account.userAlias().trim();
        String organizationName = repository.findOrganizationName(upperAgency);
        String subject = "Forgot Password " + organizationName;
        LocalDateTime now = LocalDateTime.now();
        String assets = properties.assetBaseUrl() + "/static/images/";
        Map<String, String> values = new LinkedHashMap<>();
        values.put("xxxCreationDate", now.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
        values.put("xxxCreationDay", now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
        values.put("xxxCurrentYear", String.valueOf(now.getYear()));
        values.put("xxxAccountName", "Organization Name:" + organizationName);
        values.put("xxxContactPersonName", account.firstName() + " " + account.lastName());
        values.put("xxxPasswordResetLink", link);
        values.put("xxxContactNo", properties.mail().adminContactNo());
        values.put("xxxContactEmailId", properties.mail().adminContactEmail());
        values.put("xxxagencyxxx", upperAgency);
        values.put("xxxDashboardLogoImg", assets + "dashboard_logo.jpg");
        values.put("xxxShadowImg", assets + "shadow.jpg");
        values.put("xximage06xx", assets + "image_01.jpg");
        values.put("xxxMailImg", assets + "mail.png");
        values.put("xxxPhoneImg", assets + "phn.png");
        try {
            String body = mail.render("mail/changeForgetPassword.html", values);
            long notificationId = mail.record(new MailService.Notification(subject, to,
                    properties.mail().fromAddress(), body, MailService.STATUS_SENT, upperAgency,
                    EMAIL_OPERATION_FORGOT_PASSWORD));
            boolean sent = mail.sendHtml(subject, body, List.of(to));
            mail.markSent(notificationId, sent);
            return sent;
        } catch (RuntimeException e) {
            // Legacy: any failure here means "not sent".
            log.error("[ForgotPasswordService][sendResetMail] user {}", account.userId(), e);
            return false;
        }
    }

    // ---------------------------------------------------------------- POST /v2/auth/resetPassword

    /** Checks the link the user clicked; always 200, the outcome is in {@code message}. */
    public ForgetPasswordResponse checkLink(ForgetPasswordRequest request) {
        if (isBlank(request.agencyCode()) || isBlank(request.userId()) || isBlank(request.token())) {
            return ForgetPasswordResponse.failed(LINK_NOT_VALID);
        }
        String agencyCode;
        String userId;
        try {
            agencyCode = decode(request.agencyCode());
            userId = decode(request.userId());
        } catch (IllegalArgumentException e) {
            return ForgetPasswordResponse.failed(LINK_NOT_VALID);
        }
        int numericUserId;
        try {
            numericUserId = Integer.parseInt(userId);
        } catch (NumberFormatException e) {
            return ForgetPasswordResponse.failed(LINK_NOT_VALID);
        }
        if (agencyCode.isEmpty() || numericUserId == 0) {
            return ForgetPasswordResponse.failed(LINK_NOT_VALID);
        }
        if (findOpenLinkWithToken(agencyCode, userId, request.token()).isEmpty()) {
            return ForgetPasswordResponse.failed(LINK_EXPIRED_OR_NOT_VALID);
        }
        return new ForgetPasswordResponse(agencyCode, request.token(), userId, "OK");
    }

    // ---------------------------------------------------------------- POST /v2/auth/resetPasswordDetails

    /** Sets the new password through a valid link (agencyCode and userId are the decoded values from checkLink). */
    @Transactional
    public ResetPasswordResponse resetPassword(ChangePasswordRequest request) {
        // The token is checked first: nothing about the account is revealed without a valid link.
        Link link = findOpenLinkWithToken(request.agencyCode(), request.userId(), request.token())
                .orElseThrow(() -> LegacyApiException.badRequest(LINK_EXPIRED));
        int userId = link.agentId();

        passwordPolicy.check(request.newPassword(), userPasswords.currentHash(userId))
                .ifPresent(problem -> {
                    throw LegacyApiException.badRequest(problem);
                });
        if (passwordHistory.isReused(userId, request.newPassword())) {
            throw LegacyApiException.badRequest(PASSWORD_REUSED);
        }
        if (!userPasswords.changePassword(userId, request.newPassword())) {
            throw LegacyApiException.badRequest(RESET_FAILED);
        }
        // Legacy closed only the used link; every open link of the user is closed so none can be replayed.
        repository.closeOpenLinks(userId);
        return new ResetPasswordResponse(true, RESET_DONE);
    }

    private Optional<Link> findOpenLinkWithToken(String agencyCode, String userId, String token) {
        if (isBlank(agencyCode) || isBlank(userId) || isBlank(token)) {
            return Optional.empty();
        }
        return repository.findOpenLinks(agencyCode, userId).stream()
                .filter(l -> token.equals(l.token()))
                .findFirst();
    }

    // ---------------------------------------------------------------- helpers

    private static String encode(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    /** Lenient like legacy commons-codec: characters outside the Base64 alphabet are skipped. */
    private static String decode(String value) {
        return new String(Base64.getMimeDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isEmpty();
    }
}
