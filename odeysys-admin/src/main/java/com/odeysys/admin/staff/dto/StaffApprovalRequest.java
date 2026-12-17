package com.odeysys.admin.staff.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 1 approves, 2 rejects. */
public record StaffApprovalRequest(@NotNull @Min(1) @Max(2) Integer approvalStatus, String remarks) {
}
