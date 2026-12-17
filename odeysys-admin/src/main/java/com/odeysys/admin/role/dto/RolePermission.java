package com.odeysys.admin.role.dto;

/** Rights of a role on one screen; {@code name} is the menu key (legacy {@code PermissionDTO}). */
public record RolePermission(String name, Boolean isView, Boolean isEdit, Boolean isApprove) {
}
