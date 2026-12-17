package com.odeysys.admin.auth.service;

import com.odeysys.admin.auth.dto.AdminLoginRequest;
import com.odeysys.admin.auth.dto.AdminLoginResponse;
import com.odeysys.admin.auth.dto.LoggedUserResponse;
import com.odeysys.admin.auth.dto.MenuItem;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.repository.AdminLoginRepository;
import com.odeysys.admin.auth.repository.AdminLoginRepository.OrganizationState;
import com.odeysys.admin.auth.repository.AdminLoginRepository.UserGroup;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.UnauthorizedException;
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
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Admin login, ported from legacy {@code LoginControllerV2.loginAction} → {@code LoginApplicationServiceImpl.loginV2}
 * → {@code LoginService.loginAction}. The order of checks and every message are kept (some legacy messages end with
 * a space; the frontend shows them as they are). Errors are answered like legacy master: 401 {@code ApiError} for a
 * refused login, 403 for an expired password (the frontend then opens the change-expired-password page).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminLoginService {

    static final String NOT_AUTHORIZED =
            "Sorry, Your account is not authorized. Please contact to your administrator. ";
    static final String EMAIL_AS_USER_NAME = "Sorry, You can't use your email, you should using User name";
    static final String WRONG_PASSWORD = "Invalid credentials, Please try again.";
    static final String UNKNOWN_USER = "Invalid credentials, Please try again. ";
    static final String PASSWORD_EXPIRED = "Your password is expired, Please change your password to login";
    static final String LOCK_STORE_DOWN = "ERROR:547 Please report to the system admin ";
    static final String UNEXPECTED_ERROR = "An unexpected error occurred. Please contact the administrator.";
    static final String INVALID_USER = "Invalid User";

    /** Legacy {@code UserUtil.fillSessionbean} default when the request has no {@code selectedSite}. */
    static final int DEFAULT_SITE_ID = 1;
    static final String DEFAULT_SITE_NAME = "techtree";

    private static final int TYPE_COMPANY_STAFF = 2;
    private static final int TYPE_BRANCH_STAFF = 4;
    private static final int ORGANIZATION_TYPE_BRANCH = 2;

    private final UserRepository userRepository;
    private final AdminLoginRepository queries;
    private final LoginAttemptService loginAttempts;
    private final PasswordExpiryPolicy passwordExpiry;
    private final TrustedDeviceService trustedDevices;
    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;

    public AdminLoginResponse login(AdminLoginRequest request, HttpServletRequest httpRequest) {
        log.info("[AdminLoginService][login] userName={}", request.userName());
        User user = authenticate(request, httpRequest);

        boolean trusted = !otpService.isAdminEnabled()
                || trustedDevices.isTrusted(user.getUserId(), request.userDeviceFingerPrint());
        if (!trusted) {
            AdminLoginResponse otpStep = startOtpStep(user, httpRequest);
            if (otpStep != null) {
                return otpStep;
            }
            // No OTP channel for the user: legacy logs in directly.
        }
        return startSession(user, httpRequest);
    }

    /** After a successful OTP verification (legacy {@code prepareAdminToLogin(userId)}). */
    public void completeOtpLogin(int userId, HttpServletRequest httpRequest) {
        User user = userRepository.findById(userId).orElseThrow(() -> new BadRequestException(INVALID_USER));
        startSession(user, httpRequest);
    }

    public void logout(HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.removeAttribute(SessionAttributes.LOGGEDIN_USER);
            session.invalidate();
        }
    }

    /** Legacy {@code LoginControllerV2.getUserDetails}. */
    public LoggedUserResponse userDetails(AdminSessionUser user) {
        int roleId = queries.findFirstRoleId(user.getUserId()).filter(Objects::nonNull).orElse(-1);
        return new LoggedUserResponse(user.getUserId(), roleId, user.getUserAlias(), user.getUserName(),
                user.getEmail(), null, user.getUserType());
    }

    /**
     * Legacy {@code getUserRolePermissions}: legacy looked the user up again by alias; the session holds the id of
     * that same user.
     */
    public List<MenuItem> menuPermissions(AdminSessionUser user) {
        return MenuTreeBuilder.build(queries.findMenuPermissions(user.getUserId()));
    }

    /** Legacy {@code LoginService.loginAction} up to the trusted-device check: same order and messages. */
    private User authenticate(AdminLoginRequest request, HttpServletRequest httpRequest) {
        String userName = request.userName().trim();
        String password = request.password().trim();
        try {
            List<Integer> ids = queries.findLoginUserIds(userName);
            if (ids.size() != 1) {
                throw new UnauthorizedException(UNKNOWN_USER);
            }
            User user = userRepository.findById(ids.getFirst())
                    .orElseThrow(() -> new UnauthorizedException(UNKNOWN_USER));

            if (user.getDisableSignIn() == 0 || user.getUserStatus() == 0 || user.getUserType() == User.TYPE_AGENT
                    || !isParentActivated(user)) {
                throw new UnauthorizedException(NOT_AUTHORIZED);
            }
            if (user.getUserAlias() != null && user.getUserAlias().contains("@")) {
                throw new UnauthorizedException(EMAIL_AS_USER_NAME);
            }
            boolean passwordMatches = user.getPassword() != null
                    && passwordEncoder.matches(password, user.getPassword());
            if (!passwordMatches || loginAttempts.isLocked(user.getUserId())) {
                int attempts = loginAttempts.recordFailure(user.getUserId());
                if (attempts >= loginAttempts.maxAttempts()) {
                    // Too many failures: this device must pass OTP again next time.
                    trustedDevices.forget(user.getUserId(), request.userDeviceFingerPrint());
                }
                throw new UnauthorizedException(WRONG_PASSWORD);
            }
            if (passwordExpiry.isExpired(user)) {
                // Only this session may now set a new password (expirePassword, ported later).
                newSession(httpRequest).setAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID, user.getUserId());
                throw new ForbiddenException(PASSWORD_EXPIRED);
            }
            return user;
        } catch (LoginLockStoreUnavailableException e) {
            log.error("[AdminLoginService][authenticate] Redis unavailable", e);
            throw new UnauthorizedException(LOCK_STORE_DOWN);
        }
    }

    /**
     * Legacy {@code isParentActivated}: for company staff (type 2) and branch staff (type 4), every group's
     * organization and its parent organizations must exist and must not be inactive (status 0). Other types pass.
     */
    boolean isParentActivated(User user) {
        if (user.getUserType() != TYPE_COMPANY_STAFF && user.getUserType() != TYPE_BRANCH_STAFF) {
            return true;
        }
        for (UserGroup group : queries.findGroupsOfUser(user.getUserId())) {
            Optional<OrganizationState> organization = queries.findOrganizationOfGroup(group.groupId());
            if (organization.isEmpty() || isInactive(organization.get())) {
                return false;
            }
            Integer organizationType = organization.get().organizationType();
            if (organizationType == null) {
                continue;
            }
            Optional<OrganizationState> parent = organizationOf(group.parentGroupId());
            if (parent.isEmpty() || isInactive(parent.get())) {
                return false;
            }
            if (organizationType != ORGANIZATION_TYPE_BRANCH) {
                // The parent is a branch: its own parent (the company) must be active too.
                Optional<UserGroup> branchGroup = queries.findGroup(group.parentGroupId());
                if (branchGroup.isEmpty() || branchGroup.get().parentGroupId() == null) {
                    return false;
                }
                Optional<OrganizationState> company = organizationOf(branchGroup.get().parentGroupId());
                if (company.isEmpty() || isInactive(company.get())) {
                    return false;
                }
            }
        }
        return true;
    }

    private Optional<OrganizationState> organizationOf(Integer groupId) {
        return groupId == null ? Optional.empty() : queries.findOrganizationOfGroup(groupId);
    }

    private static boolean isInactive(OrganizationState organization) {
        return organization.status() != null && organization.status() == 0;
    }

    /**
     * Untrusted device with OTP on: answer the channel choice and remember in the session which user passed the
     * password, so only that user can finish the OTP step. Returns null when no channel is available.
     */
    private AdminLoginResponse startOtpStep(User user, HttpServletRequest httpRequest) {
        Set<AvailableChannel> channels;
        String signature;
        try {
            channels = otpService.availableChannels(user);
            if (channels.isEmpty()) {
                return null;
            }
            signature = otpService.signature(user);
        } catch (RuntimeException e) {
            log.error("[AdminLoginService][startOtpStep] OTP step failed for user {}", user.getUserId(), e);
            throw new UnauthorizedException(UNEXPECTED_ERROR);
        }
        HttpSession session = newSession(httpRequest);
        session.setAttribute(SessionAttributes.OTP_PENDING_USER_ID, user.getUserId());
        return AdminLoginResponse.otpRequired(session.getId(), signature, user.getUserId(), channels,
                ContactFormats.isValidMobileNumber(user.getMobileNo()));
    }

    /** Legacy {@code redirectToDashboard} / {@code prepareAdminToLogin} → {@code fetchUserDetail}. */
    private AdminLoginResponse startSession(User user, HttpServletRequest httpRequest) {
        AdminSessionUser sessionUser = AdminSessionUser.builder()
                .userId(user.getUserId())
                .userType(user.getUserType())
                .userAlias(user.getUserAlias())
                .userName(user.getFirstName() + " " + user.getLastName())
                .email(user.getEmail())
                .importPnr(user.getImportPnr())
                .approvalId(user.getApprovalId())
                .clientIp(httpRequest.getRemoteAddr())
                .siteId(DEFAULT_SITE_ID)
                .siteName(DEFAULT_SITE_NAME)
                .userRoles(List.copyOf(queries.findRoleNames(user.getUserId())))
                .build();

        HttpSession session = newSession(httpRequest);
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, sessionUser);
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, user.getLastModifiedPassTime());
        try {
            loginAttempts.reset(user.getUserId());
        } catch (LoginLockStoreUnavailableException e) {
            log.error("[AdminLoginService][startSession] Redis unavailable", e);
            session.invalidate();
            throw new UnauthorizedException(LOCK_STORE_DOWN);
        }
        return AdminLoginResponse.loggedIn(session.getId());
    }

    /** Always a new session id at each login step (protects against session fixation). */
    private static HttpSession newSession(HttpServletRequest httpRequest) {
        HttpSession old = httpRequest.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        return httpRequest.getSession(true);
    }
}
