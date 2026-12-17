package com.odeysys.admin.role.dto;

import jakarta.validation.constraints.NotNull;

/** {@code status}: 1 active, 0 inactive. */
public record RoleStatusRequest(@NotNull Integer status) {
}
