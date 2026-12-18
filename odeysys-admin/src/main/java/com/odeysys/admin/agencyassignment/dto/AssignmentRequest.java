package com.odeysys.admin.agencyassignment.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * The form of the assignment page. {@code agencyIds} is {@code [-11]} for every active agency of {@code branchIds}. The
 * countries only narrow the branches on the page. When an existing assignment is changed, its own category and attribute
 * count, not those sent.
 */
public record AssignmentRequest(List<Integer> countryIds,
                                @NotEmpty(message = NO_AGENCY) List<@NotNull(message = NO_AGENCY) Integer> branchIds,
                                @NotEmpty(message = NO_AGENCY) List<@NotNull(message = NO_AGENCY) Integer> agencyIds,
                                @NotNull(message = "Categories can not be null") Integer categoryId,
                                @NotNull(message = "Attribute can not be null") Integer attributeId) {

    public static final String NO_AGENCY = "Please select at least one Valid Agency.";

    private static final int ALL = -11;

    public boolean allAgencies() {
        return agencyIds.size() == 1 && agencyIds.getFirst() == ALL;
    }
}
