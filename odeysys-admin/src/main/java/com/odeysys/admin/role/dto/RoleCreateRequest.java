package com.odeysys.admin.role.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/** Legacy {@code RefactorAddRequestDTO}. */
public record RoleCreateRequest(
        @NotNull @Pattern(regexp = RoleName.PATTERN, message = RoleName.MESSAGE) String name,
        @NotNull List<RolePermission> permissions) {
}
