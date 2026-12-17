package com.odeysys.admin.branch.dto;

/** One branch (legacy {@code BranchByIdRes}); {@code branchCode} is the organization id. */
public record BranchDetails(int branchId, String branchCode, String branchName, Integer countryId, String countryName,
                            String cityName, Integer approvalStatus) {
}
