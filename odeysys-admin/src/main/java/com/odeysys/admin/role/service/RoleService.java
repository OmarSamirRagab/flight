package com.odeysys.admin.role.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.role.dto.RoleApprovalRequest;
import com.odeysys.admin.role.dto.RoleCopyRequest;
import com.odeysys.admin.role.dto.RoleCreateRequest;
import com.odeysys.admin.role.dto.RoleDetails;
import com.odeysys.admin.role.dto.RolePermission;
import com.odeysys.admin.role.dto.RoleRow;
import com.odeysys.admin.role.dto.RoleUpdateRequest;
import com.odeysys.admin.role.model.MenuRight;
import com.odeysys.admin.role.repository.RoleRepository;
import com.odeysys.admin.role.repository.RoleRepository.Decision;
import com.odeysys.admin.role.repository.RoleRepository.Filter;
import com.odeysys.admin.role.repository.RoleRepository.PermissionRow;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Roles of the admin users, with the rules of legacy {@code RoleService} and {@code RoleAppServiceImpl}. */
@Service
@RequiredArgsConstructor
public class RoleService {

    static final String ALREADY_EXISTS = "Role already exists. Please enter another role name.";
    static final String NOT_FOUND = "Role not found";
    static final String INVALID_STATUS = "Invalid value for 'status'";
    static final String INVALID_APPROVAL_STATUS = "Invalid value for 'approvalStatus'";

    private static final int ANY_ROLE = 0;
    private static final int INACTIVE = 0;
    private static final int ACTIVE = 1;
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;
    private static final int SUPER_ADMIN = 1;
    private static final int COMPANY_STAFF = 2;

    private final RoleRepository roles;

    /** Without a positive page and size every match is returned. Company staff see only what they approve. */
    public PaginatedResponse<RoleRow> search(AdminSessionUser user, String name, int status, Integer page,
                                             Integer size) {
        Filter filter = new Filter(name, status, user.getUserType() == COMPANY_STAFF ? user.getUserId() : null);
        long total = roles.count(filter);
        if (total == 0) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        int pageNumber = page == null ? 1 : page;
        boolean paged = size != null && size > 0 && pageNumber > 0;
        List<RoleRow> rows = paged
                ? roles.search(filter, size, (pageNumber - 1L) * size)
                : roles.search(filter, null, 0);
        return new PaginatedResponse<>(rows, total);
    }

    /** Empty for an unknown role and, as legacy, for a role without permissions. */
    public Optional<RoleDetails> get(int id) {
        List<PermissionRow> rows = roles.findPermissions(id);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        PermissionRow first = rows.getFirst();
        return Optional.of(new RoleDetails(first.roleName(), first.remarks() == null ? "" : first.remarks(),
                rows.stream().map(PermissionRow::permission).toList()));
    }

    public boolean nameExists(String name) {
        return !name.isEmpty() && roles.nameExists(name, ANY_ROLE);
    }

    @Transactional
    public void add(AdminSessionUser user, RoleCreateRequest request) {
        create(user, request.name(), rights(request.permissions()));
    }

    /** The copy has the permissions of the source role, and is inactive until approved. */
    @Transactional
    public void copy(AdminSessionUser user, RoleCopyRequest request) {
        requireRole(request.id());
        create(user, request.name(), roles.findRights(request.id()));
    }

    private void create(AdminSessionUser user, String name, List<MenuRight> rights) {
        if (roles.nameExists(name, ANY_ROLE)) {
            throw new ConflictException(ALREADY_EXISTS);
        }
        boolean noApprover = user.getUserType() == SUPER_ADMIN || user.getApprovalId() == null;
        int id = roles.insert(name, noApprover ? 0 : user.getApprovalId(), user.getUserId());
        roles.insertRights(id, rights, user.getUserId(), user.getUserId());
    }

    /** Replaces the name, the permissions and the approval. */
    @Transactional
    public void update(AdminSessionUser user, int id, RoleUpdateRequest request) {
        int approvalStatus = request.approvalStatus();
        if (approvalStatus < PENDING || approvalStatus > REJECTED) {
            throw new BadRequestException(INVALID_APPROVAL_STATUS);
        }
        requireRole(id);
        if (roles.nameExists(request.name(), id)) {
            throw new ConflictException(ALREADY_EXISTS);
        }
        // an approval decision is signed by the user; company staff sign every update
        boolean signed = user.getUserType() == COMPANY_STAFF || approvalStatus != PENDING;
        roles.update(id, request.name(), decision(approvalStatus, request.remarks()),
                signed ? user.getUserId() : null, user.getUserId());
        List<MenuRight> rights = rights(request.permissions());
        roles.deleteRights(id);
        roles.insertRights(id, rights, null, user.getUserId());
    }

    @Transactional
    public void approveOrReject(AdminSessionUser user, int id, RoleApprovalRequest request) {
        int approvalStatus = request.approvalStatus();
        if (approvalStatus != APPROVED && approvalStatus != REJECTED) {
            throw new BadRequestException(INVALID_APPROVAL_STATUS);
        }
        requireRole(id);
        roles.updateApproval(id, decision(approvalStatus, request.remarks().trim()), user.getUserId());
    }

    @Transactional
    public void changeStatus(AdminSessionUser user, int id, int status) {
        if (status != ACTIVE && status != INACTIVE) {
            throw new BadRequestException(INVALID_STATUS);
        }
        requireRole(id);
        roles.updateStatus(id, status, user.getUserId());
    }

    private void requireRole(int id) {
        if (!roles.exists(id)) {
            throw new NotFoundException(NOT_FOUND);
        }
    }

    private static Decision decision(int approvalStatus, String remarks) {
        return new Decision(approvalStatus, approvalStatus == APPROVED ? ACTIVE : INACTIVE, remarks);
    }

    /** Unknown screens are dropped, as legacy; the last entry wins when a screen is repeated. */
    private List<MenuRight> rights(List<RolePermission> permissions) {
        Map<String, Integer> screenIds = roles.findScreenIds();
        Map<Integer, MenuRight> rights = new LinkedHashMap<>();
        for (RolePermission permission : permissions) {
            Integer menuId = permission == null || permission.name() == null ? null : screenIds.get(permission.name());
            if (menuId != null) {
                rights.put(menuId, new MenuRight(menuId, Boolean.TRUE.equals(permission.isView()),
                        Boolean.TRUE.equals(permission.isEdit()), Boolean.TRUE.equals(permission.isApprove())));
            }
        }
        return new ArrayList<>(rights.values());
    }
}
