package com.odeysys.admin.department.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Body of add and update (legacy {@code AddOrUpdateDepartmentDTO}); add ignores approvalStatus and remarks. */
public record DepartmentRequest(
        @Size(min = 1, max = 50, message = "Department name must be between 1 and 50 characters")
        @Pattern(regexp = "^[^-\\s][a-zA-Z_\\s-]+$", message = "Department name must not start with a hyphen or whitespace and can contain letters, underscores, whitespace, and hyphens")
        @NotNull(message = "DepartmentName is required ")
        String departmentName,
        @NotNull(message = "QueueIDs are required ")
        List<Integer> queueIds,
        Integer approvalStatus,
        String remarks) {
}
