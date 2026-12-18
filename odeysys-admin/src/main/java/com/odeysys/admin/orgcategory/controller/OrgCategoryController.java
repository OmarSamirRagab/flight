package com.odeysys.admin.orgcategory.controller;

import com.odeysys.admin.orgcategory.dto.OrgCategory;
import com.odeysys.admin.orgcategory.repository.OrgCategoryRepository.Filter;
import com.odeysys.admin.orgcategory.service.OrgCategoryService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

/** Categories of agencies; same paths and bodies as legacy {@code OrganizationCategoryController}. */
@RestController
@RequestMapping("/Admin2/orgcategories")
@RequiredArgsConstructor
public class OrgCategoryController {

    private final OrgCategoryService service;

    /** {@code status}: 1 active, 0 inactive, anything else both. */
    @GetMapping
    public PaginatedResponse<OrgCategory> search(@RequestParam(required = false) String name,
                                                 @RequestParam(required = false) Boolean mandatory,
                                                 @RequestParam(required = false) Boolean multiselect,
                                                 @RequestParam(required = false) Boolean haveDefaultValue,
                                                 @RequestParam(required = false) Integer status,
                                                 @RequestParam(required = false) Boolean canEdit,
                                                 @RequestParam(required = false) Integer page,
                                                 @RequestParam(required = false) Integer size) {
        Boolean active = status == null || status != 0 && status != 1 ? null : Boolean.valueOf(status == 1);
        return service.search(new Filter(name, mandatory, multiselect, haveDefaultValue, active, canEdit), page, size);
    }

    /** What can still be assigned: active categories with their active attributes that no agency assignment has. */
    @GetMapping("/unassigned-attributes")
    public List<OrgCategory> findUnassigned() {
        return service.findUnassigned();
    }

    @GetMapping("/{id}")
    public OrgCategory get(@PathVariable int id) {
        return service.get(id);
    }

    @PostMapping
    public OrgCategory create(@RequestBody @Valid OrgCategory category, BindingResult errors) {
        refuse(errors);
        return service.create(category);
    }

    @PutMapping("/{id}")
    public OrgCategory update(@PathVariable int id, @RequestBody @Valid OrgCategory category, BindingResult errors) {
        refuse(errors);
        return service.update(id, category);
    }

    /** {@code status}: 1 or true, 0 or false. */
    @PatchMapping("/{id}/status")
    public OrgCategory updateStatus(@PathVariable int id, @RequestParam boolean status) {
        return service.updateStatus(id, status);
    }

    /** Legacy names the wrong fields in the message itself. */
    private static void refuse(BindingResult errors) {
        if (errors.hasErrors()) {
            throw new BadRequestException(errors.getFieldErrors().stream()
                    .map(error -> error.getField() + ": " + error.getDefaultMessage())
                    .sorted().collect(Collectors.joining(", ")));
        }
    }
}
