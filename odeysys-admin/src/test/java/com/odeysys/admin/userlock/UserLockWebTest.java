package com.odeysys.admin.userlock;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agent.repository.AgentRepository;
import com.odeysys.admin.agent.repository.AgentRepository.AgentRecord;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditAction;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.audit.AuditModule;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.staff.model.StaffScope;
import com.odeysys.admin.staff.repository.StaffRepository;
import com.odeysys.admin.staff.repository.StaffRepository.StaffRecord;
import com.odeysys.admin.userlock.controller.UserLockController;
import com.odeysys.admin.userlock.service.UserLockService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.otp.model.UserOtp;
import com.odeysys.common.otp.repository.UserOtpRepository;
import com.odeysys.common.security.LoginAttemptService;
import com.odeysys.common.security.LoginAttemptService.LoginLockStoreUnavailableException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The lock calls as the staff and agent pages of the frontend send them, down to the stores. */
@WebMvcTest(controllers = UserLockController.class, properties = {
        "odeysys.web.allowed-origins=https://admin.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.messaging.url=http://localhost:1",
        "odeysys.messaging.client-id=test",
        "odeysys.messaging.api-key=test",
        "odeysys.messaging.accept=application/json"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class, UserLockService.class})
class UserLockWebTest {

    private static final int BRANCH_ADMIN = 6;
    private static final int STAFF = 40;
    private static final int AGENT = 30;

    private static final String LOCKED = "{\"status\":1,\"message\":\"user is locked\"}";
    private static final String NOT_LOCKED = "{\"status\":0,\"message\":\"user is not locked\"}";
    private static final String UNLOCKED = "{\"status\":1,\"message\":\"user is unlocked successfully\"}";
    private static final String ALREADY_UNLOCKED = "{\"status\":0,\"message\":\"user is already unlocked\"}";
    private static final String REDIS_DOWN = "{\"status\":3,\"message\":\"Internal Server Error\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserRepository users;

    @MockitoBean
    private StaffRepository staff;

    @MockitoBean
    private AgentRepository agents;

    @MockitoBean
    private UserOtpRepository otps;

    @MockitoBean
    private LoginAttemptService loginAttempts;

    @MockitoBean
    private AuditLog auditLog;

    private final UserOtp otp = mock(UserOtp.class);

    @BeforeEach
    void someUsers() {
        user(9, 1);
        user(STAFF, 4);
        user(AGENT, User.TYPE_AGENT);
        when(otps.findByUserId(anyInt())).thenReturn(Optional.of(otp));
    }

    private void user(int id, int type) {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(user.getUserType()).thenReturn(type);
        when(user.getFirstName()).thenReturn("Name" + id);
        when(user.getUserStatus()).thenReturn(1);
        when(users.findById(id)).thenReturn(Optional.of(user));
    }

    private static MockHttpSession session(int userType) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER,
                AdminSessionUser.builder().userId(9).userType(userType).build());
        return session;
    }

    private ResultActions check(int userType, int id) throws Exception {
        return mvc.perform(get("/Admin2/UserLockManager/checkStatus?id=" + id).session(session(userType)));
    }

    private ResultActions unlock(int userType, int id) throws Exception {
        return mvc.perform(patch("/Admin2/UserLockManager/unlockUser?id=" + id).session(session(userType))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":0}"));
    }

    private void otpLocked() {
        when(otp.isLockedAt(any(LocalDateTime.class))).thenReturn(true);
    }

    @Test
    void needsASessionAndAnId() throws Exception {
        mvc.perform(get("/Admin2/UserLockManager/checkStatus?id=40")).andExpect(status().isTemporaryRedirect());
        mvc.perform(patch("/Admin2/UserLockManager/unlockUser?id=40")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get("/Admin2/UserLockManager/checkStatus").session(session(1))).andExpect(status().isBadRequest());
        verifyNoInteractions(loginAttempts, auditLog);
    }

    @Test
    void eitherLockCounts() throws Exception {
        check(1, STAFF).andExpect(status().isOk()).andExpect(content().string(NOT_LOCKED));
        when(loginAttempts.isLocked(STAFF)).thenReturn(true);
        check(1, STAFF).andExpect(content().string(LOCKED));
        when(loginAttempts.isLocked(STAFF)).thenReturn(false);
        otpLocked();
        check(1, STAFF).andExpect(content().string(LOCKED));
    }

    @Test
    void unlocksStaff() throws Exception {
        when(loginAttempts.isLocked(STAFF)).thenReturn(true);
        unlock(1, STAFF).andExpect(status().isOk()).andExpect(content().string(UNLOCKED));
        verify(otp).reset();
        verify(otp).status(UserOtp.STATUS_PENDING);
        verify(otps).save(otp);
        verify(loginAttempts).unlock(STAFF);
        verify(auditLog).record(any(), eq(AuditAction.UNLOCK),
                eq(new AuditLog.Subject(AuditModule.STAFF, STAFF, "Name40")), eq(1));
    }

    @Test
    void unlocksAnAgentOfTheOwnBranches() throws Exception {
        otpLocked();
        when(agents.find(anyInt(), any())).thenReturn(Optional.empty());
        unlock(BRANCH_ADMIN, AGENT).andExpect(status().isNotFound());

        when(agents.find(AGENT, new AgencyScope(9))).thenReturn(Optional.of(new AgentRecord("AGN1:e", "n", "e", "p", true)));
        unlock(BRANCH_ADMIN, AGENT).andExpect(content().string(UNLOCKED));
        verify(auditLog).record(any(), eq(AuditAction.UNLOCK),
                eq(new AuditLog.Subject(AuditModule.AGENT, AGENT, "Name30")), eq(1));
    }

    @Test
    void worksWithoutAnOtpRow() throws Exception {
        when(otps.findByUserId(STAFF)).thenReturn(Optional.empty());
        when(loginAttempts.isLocked(STAFF)).thenReturn(true);
        unlock(1, STAFF).andExpect(content().string(UNLOCKED));
        verify(otps, never()).save(any());
        verify(loginAttempts).unlock(STAFF);
    }

    @Test
    void nothingToUnlock() throws Exception {
        unlock(1, STAFF).andExpect(status().isOk()).andExpect(content().string(ALREADY_UNLOCKED));
        verify(loginAttempts, never()).unlock(anyInt());
        verify(otps, never()).save(any());
        verifyNoInteractions(auditLog);
    }

    @Test
    void staffOnlyInsideTheScope() throws Exception {
        when(loginAttempts.isLocked(STAFF)).thenReturn(true);
        when(staff.find(anyInt(), any())).thenReturn(Optional.empty());
        check(BRANCH_ADMIN, STAFF).andExpect(status().isNotFound());
        unlock(BRANCH_ADMIN, STAFF).andExpect(status().isNotFound());
        verify(loginAttempts, never()).unlock(anyInt());

        when(staff.find(STAFF, new StaffScope(9, 4))).thenReturn(Optional.of(new StaffRecord(4, "u", "n", "e", "p", "-",
                0, false, 0, false, false, 1, "")));
        unlock(BRANCH_ADMIN, STAFF).andExpect(content().string(UNLOCKED));
    }

    @Test
    void unknownUser() throws Exception {
        check(1, 777).andExpect(status().isNotFound());
        unlock(1, 777).andExpect(status().isNotFound());
    }

    @Test
    void redisDown() throws Exception {
        when(loginAttempts.isLocked(STAFF)).thenThrow(new LoginLockStoreUnavailableException(null));
        check(1, STAFF).andExpect(status().isInternalServerError()).andExpect(content().string(REDIS_DOWN));
        otpLocked();
        doThrow(new LoginLockStoreUnavailableException(null)).when(loginAttempts).unlock(AGENT);
        unlock(1, AGENT).andExpect(status().isInternalServerError()).andExpect(content().string(REDIS_DOWN));
    }
}
