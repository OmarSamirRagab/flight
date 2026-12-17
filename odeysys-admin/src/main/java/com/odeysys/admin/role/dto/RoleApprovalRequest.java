package com.odeysys.admin.role.dto;

import jakarta.validation.constraints.NotNull;

/** {@code approvalStatus}: 1 approve, 2 reject. */
public record RoleApprovalRequest(@NotNull String remarks, @NotNull Integer approvalStatus) {
}
