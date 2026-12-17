package com.odeysys.admin.role.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Copies the permissions of role {@code id} to a new role called {@code name}. */
public record RoleCopyRequest(
        @NotNull Integer id,
        @NotNull @Pattern(regexp = RoleName.PATTERN, message = RoleName.MESSAGE) String name) {
}
