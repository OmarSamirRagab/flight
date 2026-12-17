package com.odeysys.admin.department.dto;

/** {@code approvalStatus}: 1 approve, 2 reject. */
public record DepartmentApprovalRequest(Integer approvalStatus, String remarks) {
}
