package com.odeysys.admin.agency.dto;

import java.util.List;

/** No ids means every agency. */
public record AgencyStaffRequest(List<Integer> agencyIds) {
}
