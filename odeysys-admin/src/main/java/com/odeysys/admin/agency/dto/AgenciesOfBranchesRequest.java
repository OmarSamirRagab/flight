package com.odeysys.admin.agency.dto;

import java.util.List;

/**
 * @param branchIds       group ids; none, or -11 among them, means every branch
 * @param includeInactive also inactive and unapproved agencies
 */
public record AgenciesOfBranchesRequest(List<Integer> branchIds, Boolean includeInactive) {
}
