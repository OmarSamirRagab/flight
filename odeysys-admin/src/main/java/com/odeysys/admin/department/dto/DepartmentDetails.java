package com.odeysys.admin.department.dto;

import java.util.List;

/** Legacy {@code GetDepartmentByIdResponseDTO}; every field is null for an unknown department. */
public record DepartmentDetails(String departmentName, List<Integer> queueIds, String remarks) {

    public static final DepartmentDetails UNKNOWN = new DepartmentDetails(null, null, null);
}
