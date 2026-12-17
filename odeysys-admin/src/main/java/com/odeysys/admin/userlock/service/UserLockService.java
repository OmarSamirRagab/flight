package com.odeysys.admin.userlock.service;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agent.repository.AgentRepository;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditAction;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.audit.AuditModule;
import com.odeysys.admin.staff.model.StaffScope;
import com.odeysys.admin.staff.model.UserType;
import com.odeysys.admin.staff.repository.StaffRepository;
import com.odeysys.admin.userlock.dto.UserLockResponse;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.otp.model.UserOtp;
import com.odeysys.common.otp.repository.UserOtpRepository;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * A user is locked by too many wrong passwords (counter in Redis) or too many wrong or resent OTP codes
 * ({@code TT_USER_OTP}). Either one counts; the legacy check wanted both, so it called such users "not locked".
 */
@Service
@RequiredArgsConstructor
public class UserLockService {

    private static final UserLockResponse LOCKED = new UserLockResponse(1, "user is locked");
    private static final UserLockResponse NOT_LOCKED = new UserLockResponse(0, "user is not locked");
    private static final UserLockResponse UNLOCKED = new UserLockResponse(1, "user is unlocked successfully");
    private static final UserLockResponse ALREADY_UNLOCKED = new UserLockResponse(0, "user is already unlocked");

    private final UserRepository users;
    private final StaffRepository staff;
    private final AgentRepository agents;
    private final UserOtpRepository otps;
    private final LoginAttemptService loginAttempts;
    private final AuditLog auditLog;

    public UserLockResponse check(AdminSessionUser user, int id) {
        require(user, id);
        return isLocked(id, otps.findByUserId(id)) ? LOCKED : NOT_LOCKED;
    }

    @Transactional
    public UserLockResponse unlock(AdminSessionUser user, int id) {
        User target = require(user, id);
        Optional<UserOtp> otp = otps.findByUserId(id);
        if (!isLocked(id, otp)) {
            return ALREADY_UNLOCKED;
        }
        otp.ifPresent(row -> {
            row.reset();
            row.status(UserOtp.STATUS_PENDING);
            otps.save(row);
        });
        AuditModule module = target.getUserType() == User.TYPE_AGENT ? AuditModule.AGENT : AuditModule.STAFF;
        auditLog.record(user, AuditAction.UNLOCK, new AuditLog.Subject(module, id, target.getFirstName()),
                target.getUserStatus());
        // last: when Redis is down the database changes are rolled back
        loginAttempts.unlock(id);
        return UNLOCKED;
    }

    private boolean isLocked(int id, Optional<UserOtp> otp) {
        return loginAttempts.isLocked(id) || otp.filter(row -> row.isLockedAt(LocalDateTime.now())).isPresent();
    }

    /** Only the staff and agents the logged-in user can open; a super admin reaches everybody. */
    private User require(AdminSessionUser user, int id) {
        return users.findById(id)
                .filter(target -> user.getUserType() == UserType.SUPER_ADMIN
                        || (target.getUserType() == User.TYPE_AGENT
                        ? agents.find(id, AgencyScope.of(user)).isPresent()
                        : staff.find(id, StaffScope.of(user)).isPresent()))
                .orElseThrow(() -> new NotFoundException("User with id " + id + " not found."));
    }
}
