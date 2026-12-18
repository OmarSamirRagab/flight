package com.odeysys.admin.agencyassignment.service;

import com.odeysys.admin.agencyassignment.dto.AssignmentDetails;
import com.odeysys.admin.agencyassignment.dto.AssignmentRequest;
import com.odeysys.admin.agencyassignment.dto.AssignmentRow;
import com.odeysys.admin.agencyassignment.repository.AgencyAssignmentRepository;
import com.odeysys.admin.agencyassignment.repository.AgencyAssignmentRepository.AssignedAgency;
import com.odeysys.admin.agencyassignment.repository.AgencyAssignmentRepository.Assignment;
import com.odeysys.admin.agencyassignment.repository.AgencyAssignmentRepository.Attribute;
import com.odeysys.admin.agencyassignment.repository.AgencyAssignmentRepository.Category;
import com.odeysys.admin.agencyassignment.repository.AgencyAssignmentRepository.Filter;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * Gives the attributes of the agency categories (such as classification A to Z) to agencies. Every admin user works on all
 * branches, as in legacy. A change locks the category first and then reads what is committed by that time.
 */
@Service
@RequiredArgsConstructor
public class AgencyAssignmentService {

    static final String NOT_FOUND = "No Assignment was found with this id";
    static final String ATTRIBUTE_ASSIGNED = "Attribute is assigned Before.";
    static final String AGENCY_ASSIGNED = "All or some selected agencies already have attribute assigned under same category.";
    static final String ALL_ASSIGNED =
            "All agencies are already assigned on other attributes under the selected single select category";
    static final String INACTIVE = "Cannot activate assignation. The selected category/Attribute is inactive.";
    static final String DEFAULT_NEEDS_AGENCY = "Classification ‘C’ assignation cannot be completely unassigned , "
            + "At least one agency must remain assigned to Classification ‘C’ ";
    static final String ONE_CATEGORY = "You MUST select at most one category";
    static final String INVALID_STATUS = "Status must be 0 or 1.";

    /** New agencies get this classification, so its assignment always stays. */
    private static final String DEFAULT_CATEGORY = "Classification";
    private static final String DEFAULT_CLASSIFICATION = "C";

    private static final int NONE = 0;

    private final AgencyAssignmentRepository assignments;

    public PaginatedResponse<AssignmentRow> search(List<Integer> categoryIds, List<Integer> attributeIds, int status, Integer page,
                                                   Integer size) {
        return assignments.search(new Filter(categoryIds, attributeIds, status), Page.of(page, size));
    }

    /** The agencies of the assignments of one category, active or not; an empty sheet when there are none. */
    public LegacyXls export(List<Integer> categoryIds, List<Integer> attributeIds) {
        if (categoryIds.size() != 1) {
            throw new BadRequestException(ONE_CATEGORY);
        }
        List<AssignedAgency> agencies = assignments.findAssignedAgencies(new Filter(categoryIds, attributeIds, -1));
        LegacyXls xls = new LegacyXls("Agency Assignment", 18).centered();
        if (agencies.isEmpty()) {
            return xls;
        }
        List<String> headers = List.of("Category Name", "Attribute Name", "Assignation Status", "Agency Name", "Agency Code");
        xls.title("Agency Assignment Report ", 14, 3).header(headers);
        for (AssignedAgency agency : agencies) {
            xls.row(Arrays.asList(agency.categoryName(), agency.attributeName(),
                    agency.status() == 1 ? "ACTIVE" : "IN_ACTIVE", agency.agencyName(), agency.agencyCode()));
        }
        return xls.closingRow(headers.size());
    }

    public AssignmentDetails get(int id, boolean withOrganizations) {
        Assignment assignment = find(id);
        int categoryId = assignment.category().id();
        int attributeId = assignment.attribute().id();
        return withOrganizations
                ? new AssignmentDetails(categoryId, attributeId, assignments.findAgencies(id), assignments.findBranches(id),
                        assignments.findCountries(id))
                : new AssignmentDetails(categoryId, attributeId, null, null, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int create(AdminSessionUser user, AssignmentRequest request) {
        Category category = assignments.lockCategory(request.categoryId()).orElseThrow(
                () -> new NotFoundException("OrganizationCategory not found for id: " + request.categoryId()));
        Attribute attribute = usableAttribute(category, request.attributeId());
        if (assignments.isAssigned(attribute.id())) {
            throw new ConflictException(ATTRIBUTE_ASSIGNED);
        }
        checkAgencies(category, attribute, request, NONE);
        int id = assignments.insert(attribute.id(), user.getUserId());
        assignAgencies(id, category, attribute, request, user);
        return id;
    }

    private Attribute usableAttribute(Category category, int attributeId) {
        List<Attribute> attributes = assignments.findAttributes(category.id());
        if (attributes.isEmpty()) {
            throw new BadRequestException("No attributes are configured for the selected category type [" + category.name() + "].");
        }
        if (!category.active()) {
            throw inactive(category);
        }
        Attribute attribute = attributes.stream().filter(one -> one.id() == attributeId).findFirst().orElseThrow(
                () -> new BadRequestException("Attribute with id " + attributeId + " do not exist"));
        if (!attribute.active()) {
            throw inactive(category);
        }
        return attribute;
    }

    private static BadRequestException inactive(Category category) {
        return new BadRequestException("Category/Attribute " + category.name() + " is inActive");
    }

    /** Replaces the agencies of the assignment. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void overwrite(AdminSessionUser user, int id, AssignmentRequest request) {
        Assignment assignment = lock(id);
        checkAgencies(assignment.category(), assignment.attribute(), request, assignment.attribute().id());
        assignments.unassignAll(id);
        assignAgencies(id, assignment.category(), assignment.attribute(), request, user);
        assignments.touch(id, user.getUserId());
    }

    /** Adds agencies; those that have the attribute keep it. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void assign(AdminSessionUser user, int id, AssignmentRequest request) {
        Assignment assignment = lock(id);
        checkAgencies(assignment.category(), assignment.attribute(), request, NONE);
        assignAgencies(id, assignment.category(), assignment.attribute(), request, user);
        assignments.touch(id, user.getUserId());
    }

    /** {@code except}: an attribute whose agencies are free to be assigned, because it is being overwritten. */
    private void checkAgencies(Category category, Attribute attribute, AssignmentRequest request, int except) {
        if (request.allAgencies()) {
            if (!category.multiSelect() && !assignments.hasFreeAgency(category, request.branchIds(), except)) {
                throw new ConflictException(ALL_ASSIGNED);
            }
            return;
        }
        if (assignments.countAgencies(request.agencyIds(), request.branchIds()) != new HashSet<>(request.agencyIds()).size()) {
            throw new BadRequestException(AssignmentRequest.NO_AGENCY);
        }
        if (!category.multiSelect() && assignments.hasOtherAttribute(category, attribute, request.agencyIds())) {
            throw new ConflictException(AGENCY_ASSIGNED);
        }
    }

    private void assignAgencies(int id, Category category, Attribute attribute, AssignmentRequest request, AdminSessionUser user) {
        if (request.allAgencies()) {
            assignments.assignAll(id, category, attribute, request.branchIds(), user.getUserId());
        } else {
            assignments.assign(id, attribute, request.agencyIds(), user.getUserId());
        }
    }

    /** Without any agency left the assignment is deleted, so the attribute can be assigned again. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void unassign(AdminSessionUser user, int id, AssignmentRequest request) {
        Assignment assignment = lock(id);
        if (request.allAgencies()) {
            throw new BadRequestException(AssignmentRequest.NO_AGENCY);
        }
        boolean agencyLeft = assignments.hasOtherAgency(id, request.agencyIds());
        if (!agencyLeft && DEFAULT_CATEGORY.equalsIgnoreCase(assignment.category().name())
                && DEFAULT_CLASSIFICATION.equalsIgnoreCase(assignment.attribute().name())) {
            throw new ConflictException(DEFAULT_NEEDS_AGENCY);
        }
        assignments.unassign(id, request.agencyIds());
        if (agencyLeft) {
            assignments.touch(id, user.getUserId());
        } else {
            assignments.delete(id);
        }
    }

    /** Sets the status, or switches it when {@code status} is null. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void updateStatus(AdminSessionUser user, int id, Integer status) {
        if (status != null && status != 0 && status != 1) {
            throw new BadRequestException(INVALID_STATUS);
        }
        Assignment assignment = lock(id);
        int switched = assignment.status() == 1 ? 0 : 1;
        int updated = status == null ? switched : status;
        if (updated == 1 && !(assignment.category().active() && assignment.attribute().active())) {
            throw new ConflictException(INACTIVE);
        }
        assignments.updateStatus(id, updated, user.getUserId());
    }

    /** The assignment as it is once its category is locked. */
    private Assignment lock(int id) {
        assignments.lockCategory(find(id).category().id());
        return find(id);
    }

    private Assignment find(int id) {
        return assignments.find(id).orElseThrow(() -> new BadRequestException(NOT_FOUND));
    }
}
