package com.odeysys.admin.auth.dto;

import java.util.List;

/** Second menu level of {@code GET /Admin2/userRolePermission}; same JSON as legacy {@code SubMenuItem}. */
public record SubMenuItem(String key, Integer index, List<MenuTab> tabs) {
}
