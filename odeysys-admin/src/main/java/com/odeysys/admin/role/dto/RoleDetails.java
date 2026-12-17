package com.odeysys.admin.role.dto;

import java.util.List;

/** Legacy {@code GetByIdResponseDTO}. */
public record RoleDetails(String name, String remarks, List<RolePermission> permissions) {
}
