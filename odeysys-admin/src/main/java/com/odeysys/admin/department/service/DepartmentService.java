package com.odeysys.admin.department.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.ContentIdRepository;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.common.repository.EnumValueRepository.EnumValue;
import com.odeysys.admin.department.dto.DepartmentApprovalRequest;
import com.odeysys.admin.department.dto.DepartmentDetails;
import com.odeysys.admin.department.dto.DepartmentRequest;
import com.odeysys.admin.department.dto.DepartmentRow;
import com.odeysys.admin.department.dto.QueueItem;
import com.odeysys.admin.department.repository.DepartmentRepository;
import com.odeysys.admin.department.repository.DepartmentRepository.Department;
import com.odeysys.admin.department.repository.DepartmentRepository.Filter;
import com.odeysys.admin.department.repository.DepartmentRepository.Update;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Departments of the company, with the rules of legacy {@code DepartmentApplicationServiceImpl}. */
@Service
@RequiredArgsConstructor
public class DepartmentService {

    static final String ALREADY_EXISTS = "Department already exist";
    /** The trailing space is legacy's. */
    static final String NOT_FOUND = "This Department is not found ";
    static final String MAPPED_TO_STAFF = "Department Mapped To Staff You Need To Delete The Staff First";
    static final String UPDATE_UNKNOWN = "There is something went wrong";
    static final String INVALID_STATUS = "Invalid value for 'status'";
    static final String INVALID_APPROVAL_STATUS = "Invalid value for 'approvalStatus'";

    private static final String QUEUE_STATUS = "QUEUE_STATUS";
    private static final int DELETED = -1;
    private static final int INACTIVE = 0;
    private static final int ACTIVE = 1;
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;
    private static final int SUPER_ADMIN = 1;
    private static final int COMPANY_STAFF = 2;

    private final DepartmentRepository departments;
    private final EnumValueRepository enumValues;
    private final ContentIdRepository contentIds;

    /** Without a positive page and size every match is returned. Company staff see only what they approve. */
    public PaginatedResponse<DepartmentRow> search(AdminSessionUser user, String name, int status, Integer page,
                                                   Integer size) {
        Filter filter = new Filter(name, status, user.getUserType() == COMPANY_STAFF ? user.getUserId() : null);
        long total = departments.count(filter);
        if (total == 0) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        int pageNumber = page == null ? 1 : page;
        boolean paged = size != null && size > 0 && pageNumber > 0;
        List<DepartmentRow> rows = paged
                ? departments.search(filter, size, (pageNumber - 1L) * size)
                : departments.search(filter, null, 0);
        return new PaginatedResponse<>(rows, total);
    }

    public DepartmentDetails get(int id) {
        return departments.findById(id)
                .map(found -> new DepartmentDetails(found.name(), departments.findQueueIds(id), found.approvalRemarks()))
                .orElse(DepartmentDetails.UNKNOWN);
    }

    public List<QueueItem> queues() {
        return enumValues.findByType(QUEUE_STATUS).stream()
                .map(queue -> new QueueItem(queue.value(), queue.code()))
                .toList();
    }

    /** The department's own, unchanged name is not a duplicate. */
    public boolean isDuplicate(String name, Integer id) {
        if (id != null && departments.findById(id).filter(own -> name.equals(own.name())).isPresent()) {
            return false;
        }
        return departments.nameExists(name);
    }

    @Transactional
    public void add(AdminSessionUser user, DepartmentRequest request) {
        if (departments.nameExists(request.departmentName())) {
            throw new ConflictException(ALREADY_EXISTS);
        }
        int id = contentIds.next();
        Integer approvalUserId = user.getUserType() == SUPER_ADMIN ? Integer.valueOf(0) : user.getApprovalId();
        departments.insert(id, request.departmentName(), user.getSiteId(), approvalUserId, user.getUserId());
        departments.replaceQueues(id, knownQueues(request.queueIds()));
    }

    @Transactional
    public void update(AdminSessionUser user, int id, DepartmentRequest request) {
        Department current = findNotDeleted(id).orElseThrow(() -> new BadRequestException(UPDATE_UNKNOWN));
        String name = request.departmentName();
        if (!name.equals(current.name()) && departments.nameExists(name)) {
            throw new ConflictException(ALREADY_EXISTS);
        }
        int approvalStatus = request.approvalStatus() == null ? PENDING : request.approvalStatus();
        if (approvalStatus < PENDING || approvalStatus > REJECTED) {
            throw new BadRequestException(INVALID_APPROVAL_STATUS);
        }
        // an approval decision is signed by the user; company staff sign every update
        boolean signed = user.getUserType() == COMPANY_STAFF || approvalStatus != PENDING;
        departments.update(new Update(id, name, statusFor(approvalStatus), approvalStatus, request.remarks(),
                signed ? user.getUserId() : null, user.getUserId()));
        departments.replaceQueues(id, knownQueues(request.queueIds()));
    }

    /** {@code false} when there is no such department (answered 404 without a body, as legacy). */
    @Transactional
    public boolean approveOrReject(AdminSessionUser user, int id, DepartmentApprovalRequest request) {
        Integer decision = request.approvalStatus();
        if (decision == null || (decision != APPROVED && decision != REJECTED)) {
            throw new BadRequestException(INVALID_APPROVAL_STATUS);
        }
        if (findNotDeleted(id).isEmpty()) {
            return false;
        }
        String remarks = request.remarks() == null ? "" : request.remarks().trim();
        departments.updateApproval(id, decision, statusFor(decision), remarks, user.getUserId());
        return true;
    }

    @Transactional
    public void changeStatus(int id, Integer status) {
        if (status == null || (status != ACTIVE && status != INACTIVE)) {
            throw new BadRequestException(INVALID_STATUS);
        }
        requireNotDeleted(id);
        departments.updateStatus(id, status);
    }

    /** Soft delete; refused while staff belong to the department. */
    @Transactional
    public void delete(int id) {
        requireNotDeleted(id);
        if (departments.hasStaff(id)) {
            throw new ConflictException(MAPPED_TO_STAFF);
        }
        departments.updateStatus(id, DELETED);
    }

    private void requireNotDeleted(int id) {
        if (findNotDeleted(id).isEmpty()) {
            throw new NotFoundException(NOT_FOUND);
        }
    }

    private Optional<Department> findNotDeleted(int id) {
        return departments.findById(id).filter(found -> found.status() != null && found.status() != DELETED);
    }

    private static int statusFor(int approvalStatus) {
        return approvalStatus == APPROVED ? ACTIVE : INACTIVE;
    }

    /** Unknown queue ids are dropped, as legacy; a repeated id is stored once. */
    private List<Integer> knownQueues(List<Integer> queueIds) {
        Set<Integer> known = enumValues.findByType(QUEUE_STATUS).stream().map(EnumValue::code)
                .collect(Collectors.toSet());
        return queueIds.stream().filter(id -> id != null && known.contains(id)).distinct().toList();
    }
}
