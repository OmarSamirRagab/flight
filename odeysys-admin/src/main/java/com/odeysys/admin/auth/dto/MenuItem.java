package com.odeysys.admin.auth.dto;

import java.util.List;

/** A top-level menu of {@code GET /Admin2/userRolePermission}; same JSON as legacy {@code MenuItem}. */
public record MenuItem(String key, Integer index, List<SubMenuItem> submenuItems) {
}
