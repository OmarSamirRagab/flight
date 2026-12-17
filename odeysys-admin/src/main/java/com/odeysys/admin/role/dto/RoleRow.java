package com.odeysys.admin.role.dto;

/** One row of the role list (legacy {@code SearchResponseDTO}). */
public record RoleRow(Integer id, String name, Integer status, Integer approvalStatus) {
}
