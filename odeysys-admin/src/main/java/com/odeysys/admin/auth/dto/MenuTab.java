package com.odeysys.admin.auth.dto;

/** Third menu level of {@code GET /Admin2/userRolePermission}; same JSON as legacy {@code Tab}. */
public record MenuTab(String key, Integer index, MenuPermission permissions) {
}
