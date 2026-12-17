package com.odeysys.admin.staff.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Staff list filters; a negative {@code status} means any. */
public record StaffSearchRequest(String staffName, String userName, Integer branchId, List<Integer> departmentIds,
                                 Integer designationId, @NotNull Integer status) {
}
