package com.odeysys.admin.staff.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditAction;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.audit.AuditModule;
import com.odeysys.admin.staff.dto.StaffApprovalRequest;
import com.odeysys.admin.staff.dto.StaffDetails;
import com.odeysys.admin.staff.dto.StaffRequest;
import com.odeysys.admin.staff.dto.StaffRow;
import com.odeysys.admin.staff.dto.StaffSearchRequest;
import com.odeysys.admin.staff.model.StaffData;
import com.odeysys.admin.staff.model.StaffScope;
import com.odeysys.admin.staff.model.UserType;
import com.odeysys.admin.staff.repository.StaffRepository;
import com.odeysys.admin.staff.repository.StaffRepository.Approval;
import com.odeysys.admin.staff.repository.StaffRepository.StaffRecord;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.security.password.PasswordGenerator;
import com.odeysys.common.security.password.PasswordHistoryService;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Admin users, with the rules of legacy {@code StaffApplicationServiceImpl} and {@code StaffService}. E-mails are sent
 * after the change is committed; one that fails does not undo it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffService {

    static final String ROLES_REQUIRED = "User roles should be provided";
    static final String INVALID_PHONE = "Invalid primary phone number format. Expected format: phoneCode-phoneNum";
    static final String INVALID_SECONDARY_PHONE =
            "Invalid secondary phone number format. Expected format: phoneCode-phoneNum";
    static final String APPROVAL_STATUS_REQUIRED = "Approval status is required";
    static final String REMARKS_REQUIRED = "Remarks is required";
    static final String INVALID_APPROVAL_STATUS = "Invalid value for 'approvalStatus'";
    static final String INVALID_USER_TYPE = "Invalid value for 'userType'";
    static final String USER_NAME_WITH_AT = "The UserName mustn't contain'@'.";
    static final String USER_NAME_TAKEN = "Username already exists";
    static final String NOT_CREATED = "Staff cannot be saved. Please try again.";
    static final String NOT_UPDATED = "Staff cannot be updated. Please try again.";

    private static final int NOBODY = 0;
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;
    private static final String NO_PHONE = "-";

    /** The user types of the staff form, with the role a user gets when none is chosen. */
    private static final Map<Integer, String> DEFAULT_ROLES = Map.of(
            UserType.STAFF_USER, "",
            UserType.BRANCH_ADMIN, "BranchAdminRole",
            UserType.MIDOFFICE_ADMIN, "MidofficeAdminRole",
            UserType.MIDOFFICE_STAFF, "MidofficeStaffRole");

    private final StaffRepository staff;
    private final PasswordEncoder passwordEncoder;
    private final PasswordHistoryService passwordHistory;
    private final AuditLog auditLog;
    private final StaffMailer mailer;
    private final TransactionTemplate transaction;

    // ---------------------------------------------------------------- read

    /** Without a positive page and size every match is returned. */
    public PaginatedResponse<StaffRow> search(AdminSessionUser user, StaffSearchRequest filter, Integer page,
                                              Integer size) {
        StaffScope scope = StaffScope.of(user);
        long total = staff.count(filter, scope);
        if (total == 0) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        int pageNumber = page == null ? 1 : page;
        boolean paged = size != null && size > 0 && pageNumber > 0;
        List<StaffRow> rows = paged
                ? staff.search(filter, scope, size, (pageNumber - 1L) * size)
                : staff.search(filter, scope, null, 0);
        return new PaginatedResponse<>(rows, total);
    }

    public StaffDetails get(AdminSessionUser user, int id) {
        return staff.find(id, StaffScope.of(user)).map(found -> details(id, found)).orElse(StaffDetails.UNKNOWN);
    }

    private StaffDetails details(int id, StaffRecord found) {
        return new StaffDetails(found.userType(), staff.findCountryIds(id), staff.findBranchIds(id),
                staff.findDepartmentIds(id), found.designation(), staff.findRoleIds(id), nullToEmpty(found.name()),
                nullToEmpty(found.email()), found.importPnr(), displayPhone(found.phone()),
                displayPhone(found.secondaryPhone()), found.undercut(), found.undercutBelowNetPrice(),
                nullToEmpty(found.userName()), found.approverId(), found.approvalStatus(), nullToEmpty(found.remarks()));
    }

    private static String displayPhone(String stored) {
        return stored == null || NO_PHONE.equals(stored) ? "" : stored;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** The staff member's own name ({@code userId}) does not count as taken. */
    public boolean userNameExists(String userName, Integer userId) {
        if (userId != null && staff.findStaffUserName(userId).filter(userName::equals).isPresent()) {
            return false;
        }
        return staff.userNameExists(userName, NOBODY);
    }

    // ---------------------------------------------------------------- create

    /** The new user waits for approval, and gets the login name and a generated password by e-mail. */
    public void create(AdminSessionUser user, StaffRequest request) {
        requireKnownType(request.userType());
        int userType = switch (user.getUserType()) {
            case UserType.BRANCH_ADMIN, UserType.STAFF_USER -> UserType.STAFF_USER;
            case UserType.MIDOFFICE_ADMIN, UserType.MIDOFFICE_STAFF -> UserType.MIDOFFICE_STAFF;
            default -> request.userType();
        };
        StaffData data = check(request, userType);
        requireUserNameWithoutAt(data.userName());
        requireFreeUserName(data.userName(), NOBODY);

        String password = PasswordGenerator.generate();
        int approvalUserId = user.getUserType() == UserType.SUPER_ADMIN ? NOBODY : user.getUserId();
        store(NOT_CREATED, () -> {
            int id = staff.insert(data, passwordEncoder.encode(password), approvalUserId);
            passwordHistory.record(id, password);
            auditLog.record(user, AuditAction.NEW, subject(id, data.userName()), current(id));
        });
        mailer.sendCredentials(data, password, staff.findOrganizationId(data.branchIds().getFirst()).orElse(null));
    }

    // ---------------------------------------------------------------- change

    /** Replaces everything but the password, including the approval. */
    public void update(AdminSessionUser user, int id, StaffRequest request) {
        requireKnownType(request.userType());
        StaffRecord before = require(user, id);
        if (request.approvalStatus() == null) {
            throw new BadRequestException(APPROVAL_STATUS_REQUIRED);
        }
        if (request.remarks() == null || request.remarks().isBlank()) {
            throw new BadRequestException(REMARKS_REQUIRED);
        }
        int approvalStatus = request.approvalStatus();
        if (approvalStatus < PENDING || approvalStatus > REJECTED) {
            throw new BadRequestException(INVALID_APPROVAL_STATUS);
        }
        int userType = switch (user.getUserType()) {
            case UserType.BRANCH_ADMIN -> UserType.STAFF_USER;
            case UserType.MIDOFFICE_ADMIN -> UserType.MIDOFFICE_STAFF;
            case UserType.STAFF_USER, UserType.MIDOFFICE_STAFF -> before.userType();
            default -> request.userType();
        };
        StaffData data = check(request, userType);
        if (!data.userName().equals(before.userName())) {
            requireUserNameWithoutAt(data.userName());
            requireFreeUserName(data.userName(), id);
        }
        Approval approval = approval(approvalStatus, request.remarks(),
                approvalStatus == PENDING ? null : user.getUserId());
        store(NOT_UPDATED, () -> {
            StaffDetails old = details(id, before);
            staff.update(id, data, approval, staff.onlyOdrBranches(data.branchIds()));
            AuditLog.Subject subject = subject(id, data.userName());
            auditLog.recordEdit(user, subject, current(id), old);
            if (approvalStatus != PENDING) {
                auditLog.record(user, decisionAction(approvalStatus), subject, approvalStatus);
            }
        });
    }

    public void approveOrReject(AdminSessionUser user, int id, StaffApprovalRequest request) {
        StaffRecord found = require(user, id);
        int approvalStatus = request.approvalStatus();
        String remarks = request.remarks() == null ? "" : request.remarks().trim();
        store(NOT_UPDATED, () -> {
            staff.updateApproval(id, approval(approvalStatus, remarks, user.getUserId()));
            auditLog.record(user, decisionAction(approvalStatus), subject(id, found.userName()), approvalStatus);
        });
        mailer.sendDecision(found.name(), found.email(), approvalStatus == APPROVED);
    }

    public void changeStatus(AdminSessionUser user, int id, int status) {
        StaffRecord found = require(user, id);
        store(NOT_UPDATED, () -> {
            staff.updateStatus(id, status);
            auditLog.record(user, status == 1 ? AuditAction.ACTIVATE : AuditAction.DEACTIVATE,
                    subject(id, found.userName()), status);
        });
    }

    // ---------------------------------------------------------------- rules

    /** All or nothing; values the database refuses (too long, unknown role, name just taken) are the caller's error. */
    private void store(String failure, Runnable change) {
        try {
            transaction.executeWithoutResult(status -> change.run());
        } catch (DataIntegrityViolationException e) {
            log.warn("[StaffService][store] refused by the database", e);
            throw new BadRequestException(failure);
        }
    }

    private StaffRecord require(AdminSessionUser user, int id) {
        return staff.find(id, StaffScope.of(user))
                .orElseThrow(() -> new NotFoundException("Staff with id " + id + " not found."));
    }

    private StaffDetails current(int id) {
        return details(id, staff.find(id, new StaffScope(null, null)).orElseThrow());
    }

    private StaffData check(StaffRequest request, int userType) {
        List<Integer> roleIds = roles(request.roleIds(), userType);
        String phone = phone(request.employeePhone(), INVALID_PHONE);
        String secondaryPhone = request.secondaryPhoneNumber() == null ? NO_PHONE
                : phone(request.secondaryPhoneNumber(), INVALID_SECONDARY_PHONE);
        return new StaffData(userType, request.userName(), request.employeeName(), request.employeeEmail(), phone,
                secondaryPhone, request.approverList(), Boolean.TRUE.equals(request.importPnrOption()),
                request.isUndercut(), request.isUndercutBelowNetPrice(),
                request.operatingCountryIds().stream().distinct().toList(),
                request.branchIds().stream().distinct().toList(),
                staff.usableDepartments(request.departmentIds().stream().distinct().toList()), roleIds);
    }

    private static void requireKnownType(int userType) {
        if (!DEFAULT_ROLES.containsKey(userType)) {
            throw new BadRequestException(INVALID_USER_TYPE);
        }
    }

    private List<Integer> roles(List<Integer> requested, int userType) {
        List<Integer> roleIds = requested == null ? List.of()
                : requested.stream().filter(Objects::nonNull).distinct().toList();
        return roleIds.isEmpty()
                ? List.of(staff.findUsableRoleId(DEFAULT_ROLES.get(userType))
                        .orElseThrow(() -> new BadRequestException(ROLES_REQUIRED)))
                : roleIds;
    }

    private static String phone(String value, String error) {
        String[] parts = value.split("-");
        if (parts.length != 2) {
            throw new BadRequestException(error);
        }
        return parts[0].trim() + "-" + parts[1].trim();
    }

    private static void requireUserNameWithoutAt(String userName) {
        if (userName.contains("@")) {
            throw new BadRequestException(USER_NAME_WITH_AT);
        }
    }

    private void requireFreeUserName(String userName, int exceptId) {
        if (staff.userNameExists(userName, exceptId)) {
            throw new ConflictException(USER_NAME_TAKEN);
        }
    }

    private static Approval approval(int approvalStatus, String remarks, Integer decidedBy) {
        return new Approval(approvalStatus, approvalStatus == APPROVED ? 1 : 0, remarks, decidedBy);
    }

    private static AuditAction decisionAction(int approvalStatus) {
        return approvalStatus == APPROVED ? AuditAction.APPROVE : AuditAction.REJECT;
    }

    private static AuditLog.Subject subject(int id, String userName) {
        return new AuditLog.Subject(AuditModule.STAFF, id, userName);
    }
}
