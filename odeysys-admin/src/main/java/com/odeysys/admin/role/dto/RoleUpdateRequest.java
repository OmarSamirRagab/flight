package com.odeysys.admin.role.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/** Legacy {@code UpdateRoleRequestDTO}; {@code approvalStatus}: 0 pending, 1 approved, 2 rejected. */
public record RoleUpdateRequest(
        @NotNull @Pattern(regexp = RoleName.PATTERN, message = RoleName.MESSAGE) String name,
        @NotNull String remarks,
        @NotNull Integer approvalStatus,
        @NotNull List<RolePermission> permissions) {
}
