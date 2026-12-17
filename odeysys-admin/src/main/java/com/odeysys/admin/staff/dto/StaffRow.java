package com.odeysys.admin.staff.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One line of the staff list; {@code userType} and {@code userRole} are names. */
@JsonPropertyOrder({"staffId", "name", "userName", "status", "approvalStatus", "userType", "userRole"})
public record StaffRow(Integer staffId, String name, String userName, Integer status, Integer approvalStatus,
                       String userType, String userRole) {
}
