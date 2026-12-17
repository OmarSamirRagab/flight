package com.odeysys.admin.report.service;

import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;

import java.util.List;

/**
 * The organization codes legacy's procedures take ({@code ReportService.getUserSessionBean}): the branches' codes, and
 * the chosen agencies' codes, "ALL" for every agency of the branches, or null for the branches' own rows.
 *
 * @param branches comma-separated branch codes
 * @param agencies comma-separated agency codes, "ALL", or null
 */
record ReportCodes(String branches, String agencies) {

    /** Null when a branch or a chosen agency has no code, so there is nothing to report. */
    static ReportCodes of(ReportScopeRepository repository, ReportOwners owners) {
        List<Integer> branchIds = owners.branchIds().stream().filter(id -> id != ReportOwners.ALL_AGENCIES).toList();
        List<String> branchCodes = repository.findOrganizationCodes(branchIds, 2);
        if (branchCodes.isEmpty()) {
            return null;
        }
        String agencies = null;
        if (owners.agencyIds().contains(ReportOwners.ALL_AGENCIES)) {
            agencies = "ALL";
        } else if (!owners.agencyIds().isEmpty()) {
            List<String> codes = repository.findOrganizationCodes(owners.agencyIds(), 3);
            if (codes.isEmpty()) {
                return null;
            }
            agencies = String.join(",", codes);
        }
        return new ReportCodes(String.join(",", branchCodes), agencies);
    }
}
