package com.odeysys.portal.auth.password;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyPlainTextException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.security.password.PasswordHistoryService;
import com.odeysys.common.security.password.PasswordPolicy;
import com.odeysys.common.user.service.UserPasswordService;
import com.odeysys.portal.auth.password.PasswordDtos.ChangeExpiredPasswordRequest;
import com.odeysys.portal.auth.password.PasswordDtos.ChangePasswordRequest;
import com.odeysys.portal.auth.password.PasswordDtos.MessageResponse;
import com.odeysys.portal.auth.session.PortalSessionUser;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Password changes. Port of legacy {@code changePasswordAction} and {@code changeExpiredPasswordAction}: same
 * messages and statuses. Fixed against legacy:
 * <ul>
 *   <li>change-password acts only on the logged-in agent (legacy trusted the {@code userId} in the body and needed
 *       no session, so anyone could test or change any user's password);</li>
 *   <li>the expired-password change acts only on the user who just proved the old password at login (legacy kept
 *       that plaintext password in the session).</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class PasswordChangeService {

    static final String CHANGED = "Password changed successfully";
    static final String OLD_PASSWORD_NULL = "Old password is null";
    static final String OLD_PASSWORD_WRONG = "Old password is wrong, Please enter correct password";
    static final String PASSWORD_REUSED = "You cannot reuse one of your recent passwords.";
    static final String TRY_AGAIN = "Please try again";

    private final PasswordPolicy passwordPolicy;
    private final PasswordHistoryService passwordHistory;
    private final UserPasswordService userPasswords;
    private final PasswordEncoder passwordEncoder;

    /** {@code POST /v2/auth/change-password} from the settings page. */
    public MessageResponse changePassword(PortalSessionUser agent, ChangePasswordRequest request) {
        if (agent == null || (request.userId() != null && !request.userId().equals(String.valueOf(agent.getUserId())))) {
            throw LegacyPlainTextException.unauthorized(TRY_AGAIN);
        }
        int userId = agent.getUserId();
        String currentHash = userPasswords.currentHash(userId);
        if (currentHash == null) {
            throw LegacyApiException.badRequest(OLD_PASSWORD_NULL);
        }
        if (request.oldPassword() == null || !passwordEncoder.matches(request.oldPassword(), currentHash.trim())) {
            throw LegacyApiException.badRequest(OLD_PASSWORD_WRONG);
        }
        passwordPolicy.check(request.newPassword(), currentHash).ifPresent(problem -> {
            throw LegacyApiException.badRequest(problem);
        });
        if (passwordHistory.isReused(userId, request.newPassword())) {
            throw LegacyApiException.badRequest(PASSWORD_REUSED);
        }
        if (!userPasswords.changePassword(userId, request.newPassword())) {
            throw LegacyPlainTextException.unauthorized(TRY_AGAIN);
        }
        return new MessageResponse(CHANGED);
    }

    /** {@code POST /v2/auth/changeExpiredPasswordAction}, right after a login answered "password expired". */
    public MessageResponse changeExpiredPassword(HttpSession session, ChangeExpiredPasswordRequest request) {
        Object pending = session == null ? null : session.getAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID);
        if (!(pending instanceof Integer userId)) {
            throw LegacyPlainTextException.unauthorized(TRY_AGAIN);
        }
        String currentHash = userPasswords.currentHash(userId);
        passwordPolicy.check(request.newPassword(), currentHash).ifPresent(problem -> {
            throw LegacyApiException.badRequest(problem);
        });
        // Legacy answers a reused password with the generic 401 on this path.
        if (passwordHistory.isReused(userId, request.newPassword())
                || !userPasswords.changePassword(userId, request.newPassword())) {
            throw LegacyPlainTextException.unauthorized(TRY_AGAIN);
        }
        session.removeAttribute(SessionAttributes.EXPIRED_PASSWORD_USER_ID);
        return new MessageResponse(CHANGED);
    }

    /** {@code GET /settings/password}: length rules shown by the frontend's password forms. */
    public PasswordDtos.PasswordSettings settings() {
        PasswordPolicy.Lengths lengths = passwordPolicy.lengths();
        return new PasswordDtos.PasswordSettings(lengths.minLength(), lengths.maxLength());
    }
}
