package com.odeysys.admin.agency.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** A user who works for an agency. */
@JsonPropertyOrder({"userStaffId", "userStaffName"})
public record AgencyStaffOption(Integer userStaffId, String userStaffName) {
}
