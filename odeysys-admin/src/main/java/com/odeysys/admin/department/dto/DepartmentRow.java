package com.odeysys.admin.department.dto;

/** One row of the department list (legacy {@code SearchDepartmentResponseRestDTO}). */
public record DepartmentRow(String departmentName, Integer departmentId, Integer status, Integer approvalStatus) {
}
