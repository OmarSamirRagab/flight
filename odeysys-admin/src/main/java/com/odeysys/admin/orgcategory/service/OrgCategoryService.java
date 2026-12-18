package com.odeysys.admin.orgcategory.service;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.orgcategory.dto.OrgCategory;
import com.odeysys.admin.orgcategory.repository.OrgCategoryRepository;
import com.odeysys.admin.orgcategory.repository.OrgCategoryRepository.Filter;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** The categories whose attributes are given to agencies (see {@code agencyassignment}). Every admin user works on all. */
@Service
@RequiredArgsConstructor
public class OrgCategoryService {

    static final String ASSIGNED = "Can't disable this Category/Attribute , you will have to disable Assignation first!";
    static final String SEVERAL_ASSIGNED =
            "Multi-Select cannot be disabled while agencies are assigned to multiple attributes under this category";
    static final String NOT_EDITABLE = "This category cannot be edited.";

    private final OrgCategoryRepository categories;

    public PaginatedResponse<OrgCategory> search(Filter filter, Integer page, Integer size) {
        return categories.search(filter, Page.of(page, size));
    }

    /** The active categories with their active attributes that have no assignment; those without any are left out. */
    public List<OrgCategory> findUnassigned() {
        Set<Integer> assigned = categories.findAssignedOptionIds();
        return categories.search(Filter.active(), Page.of(null, null)).payload().stream()
                .map(category -> category.withOptions(category.options().stream()
                        .filter(option -> !Boolean.FALSE.equals(option.status()) && !assigned.contains(option.id())).toList()))
                .filter(category -> !category.options().isEmpty())
                .toList();
    }

    public OrgCategory get(int id) {
        return categories.find(id).orElseThrow(() -> new NotFoundException("OrganizationCategory not found for id: " + id));
    }

    @Transactional
    public OrgCategory create(OrgCategory request) {
        validate(request);
        OrgCategory category = new OrgCategory(null, request.name(), request.mandatory(), request.multiselect(),
                Boolean.TRUE.equals(request.haveDefaultValue()), request.options(), request.status(),
                !Boolean.FALSE.equals(request.canEdit()));
        int id;
        try {
            id = categories.insert(category);
        } catch (DuplicateKeyException e) {
            throw duplicate(request.name());
        }
        request.options().forEach(option -> save(id, option, true));
        return get(id);
    }

    /** Attributes that are not sent stay as they are. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrgCategory update(int id, OrgCategory request) {
        validate(request);
        OrgCategory stored = lock(id);
        Set<Integer> known = stored.options().stream().map(OrgCategory.Option::id).collect(Collectors.toSet());
        request.options().stream().filter(option -> !option.isNew() && !known.contains(option.id())).findFirst().ifPresent(option -> {
            throw new ConflictException("no category Option found for ID: " + option.id());
        });
        try {
            categories.update(id, request);
        } catch (DuplicateKeyException e) {
            throw duplicate(request.name());
        }
        request.options().forEach(option -> save(id, option, option.isNew()));
        refuseInactiveButAssigned(id);
        if (!request.multiselect() && categories.hasAgencyWithSeveral(id)) {
            throw new ConflictException(SEVERAL_ASSIGNED);
        }
        return get(id);
    }

    private void save(int categoryId, OrgCategory.Option option, boolean isNew) {
        try {
            if (isNew) {
                categories.insertOption(categoryId, option);
            } else {
                categories.updateOption(option);
            }
        } catch (DuplicateKeyException e) {
            throw duplicate(option.name());
        }
    }

    private static ConflictException duplicate(String name) {
        return new ConflictException("duplicate entry value already exist and shouldn't be duplicated : " + name);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrgCategory updateStatus(int id, boolean status) {
        lock(id);
        categories.updateStatus(id, status);
        refuseInactiveButAssigned(id);
        return get(id);
    }

    /** The category as it is once it is locked. */
    private OrgCategory lock(int id) {
        categories.lock(id);
        OrgCategory category = get(id);
        if (!category.canEdit()) {
            throw new ConflictException(NOT_EDITABLE);
        }
        return category;
    }

    /** Checked after the change, which the exception rolls back. */
    private void refuseInactiveButAssigned(int id) {
        if (categories.isInactiveButAssigned(id)) {
            throw new ConflictException(ASSIGNED);
        }
    }

    private static void validate(OrgCategory category) {
        Set<String> names = new HashSet<>();
        for (OrgCategory.Option option : category.options()) {
            if (!names.add(option.name())) {
                throw new ConflictException("Duplicate Category Option name found: " + option.name());
            }
        }
        if (category.mandatory()) {
            if (category.options().isEmpty()) {
                throw new ConflictException("Mandatory category must have exactly one option at least ");
            }
            if (category.options().stream().noneMatch(OrgCategory.Option::status)) {
                throw new ConflictException("Mandatory category must have at least one option activated ");
            }
        }
    }
}
