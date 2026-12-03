package com.odeysys.portal.auth.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.PasswordExpiredException;
import com.odeysys.common.otp.service.ContactFormats;
import com.odeysys.common.otp.service.OtpService;
import com.odeysys.common.otp.service.OtpService.AvailableChannel;
import com.odeysys.common.otp.service.TrustedDeviceService;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.security.LoginAttemptService.LoginLockStoreUnavailableException;
import com.odeysys.common.security.PasswordExpiryPolicy;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.dto.LoginRequest;
import com.odeysys.portal.auth.dto.LoginResponse;
import com.odeysys.portal.auth.repository.AgentLoginRepository;
import com.odeysys.portal.auth.repository.AgentLoginRepository.CompanyDetails;
import com.odeysys.portal.auth.repository.AgentLoginRepository.OrganizationStatus;
import com.odeysys.portal.auth.model.PortalSessionUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Set;

/**
 * Agent login, ported from legacy {@code LoginApplicationServiceImpl.loginV2} → {@code LoginUserService.loginAction}
 * → {@code LoginRestService.validateUser}. The order of checks and every message are kept, because the frontend
 * shows the message as is. Failures are answered in the legacy {@code ExcDto} format (400), an expired password
 * as a plain-text 403.
 */
@Slf4j
@Service
public class AgentLoginService {

    static final String INVALID_CREDENTIALS = "Invalid credentials, Please try again.";
    static final String NOT_AUTHORIZED =
            "Sorry, Your account is not authorized. Please contact to your administrator.";
    static final String PASSWORD_EXPIRED = "Your password is expired, Please change your password to login";
    static final String LOCK_STORE_DOWN = "ERROR:547 Please report to the system admin ";
    static final String INVALID_USER_MAPPING = "Invalid User Mapping";
    static final String UNEXPECTED_ERROR = "An unexpected error occurred. Please contact the administrator.";

    private final UserRepository userRepository;
    private final AgentLoginRepository queries;
    private final LoginAttemptService loginAttempts;
    private final PasswordExpiryPolicy passwordExpiry;
    private final TrustedDeviceService trustedDevices;
    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;
    private final String instanceId;

    public AgentLoginService(UserRepository userRepository, AgentLoginRepository queries,
                             LoginAttemptService loginAttempts, PasswordExpiryPolicy passwordExpiry,
                             TrustedDeviceService trustedDevices, OtpService otpService,
                             PasswordEncoder passwordEncoder, @Value("${odeysys.instance-id}") String instanceId) {
        this.userRepository = userRepository;
        this.queries = queries;
        this.loginAttempts = loginAttempts;
        this.passwordExpiry = passwordExpiry;
        this.trustedDevices = trustedDevices;
        this.otpService = otpService;
        this.passwordEncoder = passwordEncoder;
        this.instanceId = instanceId;
    }

    public LoginResponse login(LoginRequest request, HttpServletRequest httpRequest) {
        log.info("[AgentLoginService][login] agencyCode={} email={}", request.agencyCode(), request.email());
        User user;
        try {
            user = authenticate(request);
        } catch (ExpiredPassword e) {
            // Only this session may now set a new password (changeExpiredPasswordAction).
            newSession(httpRequest).setAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID, e.userId);
            throw e;
        }

        boolean trusted = !otpService.isEnabled()
                || trustedDevices.isTrusted(user.getUserId(), request.userDeviceFingerPrint());
        if (!trusted) {
            LoginResponse otpStep = startOtpStep(user, httpRequest);
            if (otpStep != null) {
                return otpStep;
            }
            // No OTP channel configured for the user's country: legacy logs in directly.
        }
        return startSession(user, httpRequest);
    }

    /** After a successful OTP verification (legacy {@code prepareUserToLogin(userId)}). */
    public void completeOtpLogin(int userId, HttpServletRequest httpRequest) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> LegacyApiException.badRequest(INVALID_USER_MAPPING));
        startSession(user, httpRequest);
    }

    public void logout(HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.removeAttribute(SessionAttributes.LOGGEDIN_USER);
            session.invalidate();
        }
    }

    /** Legacy {@code validateUser}: same check order and messages. */
    private User authenticate(LoginRequest request) {
        String agencyCode = request.agencyCode();
        String alias = agencyCode.toUpperCase() + ":" + request.email().trim();
        String password = request.password().trim();
        try {
            User user = userRepository.findFirstByUserAlias(alias)
                    .orElseThrow(() -> LegacyApiException.badRequest(INVALID_CREDENTIALS));
            OrganizationStatus organization = queries.findOrganizationOfUser(user.getUserId())
                    .orElseThrow(() -> LegacyApiException.badRequest(INVALID_CREDENTIALS));

            boolean passwordMatches = user.getPassword() != null
                    && passwordEncoder.matches(password, user.getPassword().trim());
            if (!passwordMatches || loginAttempts.isLocked(user.getUserId())) {
                int attempts = loginAttempts.recordFailure(user.getUserId());
                if (attempts >= loginAttempts.maxAttempts()) {
                    // Too many failures: this device must pass OTP again next time.
                    trustedDevices.forget(user.getUserId(), request.userDeviceFingerPrint());
                }
                throw LegacyApiException.badRequest(INVALID_CREDENTIALS);
            }
            loginAttempts.reset(user.getUserId());

            if (passwordExpiry.isExpired(user)) {
                throw new ExpiredPassword(user.getUserId());
            }
            if (!Objects.equals(organization.organizationId(), agencyCode)) {
                throw LegacyApiException.badRequest(INVALID_CREDENTIALS);
            }
            if (!Objects.equals(organization.status(), 1) || !Objects.equals(organization.approvalStatus(), 1)) {
                throw LegacyApiException.badRequest(NOT_AUTHORIZED);
            }
            if (user.getDisableSignIn() == 0 || user.getUserStatus() == 0 || user.getUserType() != User.TYPE_AGENT) {
                throw LegacyApiException.badRequest(NOT_AUTHORIZED);
            }
            return user;
        } catch (LegacyApiException | PasswordExpiredException e) {
            throw e;
        } catch (LoginLockStoreUnavailableException e) {
            log.error("[AgentLoginService][authenticate] Redis unavailable", e);
            throw LegacyApiException.badRequest(LOCK_STORE_DOWN);
        } catch (RuntimeException e) {
            // Legacy: any other failure inside validateUser ends as "not authorized".
            log.error("[AgentLoginService][authenticate] unexpected error", e);
            throw LegacyApiException.badRequest(NOT_AUTHORIZED);
        }
    }

    /**
     * Untrusted device with OTP on: answer the channel choice, and remember in the session which user passed the
     * password so only that user can finish the OTP step. Returns null when no channel is available.
     */
    private LoginResponse startOtpStep(User user, HttpServletRequest httpRequest) {
        Set<AvailableChannel> channels;
        try {
            channels = otpService.availableChannels(user);
        } catch (RuntimeException e) {
            log.error("[AgentLoginService][startOtpStep] channel lookup failed for user {}", user.getUserId(), e);
            throw LegacyApiException.badRequest(UNEXPECTED_ERROR);
        }
        if (channels.isEmpty()) {
            return null;
        }
        HttpSession session = newSession(httpRequest);
        session.setAttribute(SessionAttributes.OTP_PENDING_USER_ID, user.getUserId());
        return LoginResponse.otpRequired(session.getId(), otpService.signature(user), user.getUserId(), channels,
                ContactFormats.isValidMobileNumber(user.getMobileNo()));
    }

    /** Legacy {@code prepareUserToLogin}. */
    private LoginResponse startSession(User user, HttpServletRequest httpRequest) {
        CompanyDetails company = queries.findCompanyDetails(user.getUserId())
                .orElseThrow(() -> LegacyApiException.badRequest(INVALID_USER_MAPPING));
        PortalSessionUser sessionUser = PortalSessionUser.builder()
                .userId(user.getUserId())
                .userType(user.getUserType())
                .userAlias(user.getUserAlias())
                .email(user.getEmail())
                .phoneNumber(user.getMobileNo())
                .agentName(user.legacyFullName())
                .agentType(queries.findAgentPosition(user.getUserId()))
                .agentId(company.agentId())
                .agencyId(company.agentId())
                .agencyCode(company.agencyCode())
                .agencyName(company.agencyName())
                .branchId(company.branchId())
                .branchCode(company.branchCode())
                .branchName(company.branchName())
                .brandId(company.brandId())
                .countryId(company.countryId())
                .countryCode(company.countryCode())
                .agencyCurrency(company.currencyCode())
                .viewCurrencyCode(company.currencyCode())
                .viewCurrencyRate(1.0)
                .actualDecimalCount(company.decimalCount())
                .roundUpStatus(company.decimalCount() == 0 ? 0 : company.roundUpStatus())
                .mappedAgencyID(company.mappedUserId() == null ? "" : company.mappedUserId())
                .bookingFrom(1)
                .importPnr(company.importPnr())
                .transferPnr(company.transferPnr())
                .nativeCommand(company.nativeCommandConsole())
                .products(queries.findProductsOfGroup(Integer.parseInt(company.agentId())))
                .build();

        HttpSession session = newSession(httpRequest);
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, sessionUser);
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, user.getLastModifiedPassTime());

        audit(sessionUser, httpRequest, session.getId());
        return LoginResponse.loggedIn(session.getId());
    }

    /** Always a new session id at each login step (protects against session fixation). */
    private static HttpSession newSession(HttpServletRequest httpRequest) {
        HttpSession old = httpRequest.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        return httpRequest.getSession(true);
    }

    /** Correct but expired password; answered like legacy (403, plain text). */
    private static final class ExpiredPassword extends PasswordExpiredException {
        private final transient Integer userId;

        ExpiredPassword(Integer userId) {
            super(PASSWORD_EXPIRED);
            this.userId = userId;
        }
    }

    /** Best effort, like legacy: a failed audit insert never blocks the login. */
    private void audit(PortalSessionUser user, HttpServletRequest httpRequest, String sessionId) {
        try {
            String ip = httpRequest.getRemoteAddr() == null ? "" : httpRequest.getRemoteAddr();
            String browser = httpRequest.getHeader("User-Agent") == null ? "" : httpRequest.getHeader("User-Agent");
            queries.insertLoginAudit(new AgentLoginRepository.LoginAudit(
                    Integer.valueOf(user.getAgencyId()), user.getAgencyCode(), user.getAgencyName(),
                    user.getUserId(), user.getAgentName(), ip, browser, sessionId, instanceId));
        } catch (RuntimeException e) {
            log.error("[AgentLoginService][audit] could not save login details for user {}", user.getUserId(), e);
        }
    }
}
