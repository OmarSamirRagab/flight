package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.staff.model.UserType;
import com.odeysys.common.error.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * The branches and agencies a report request may use. Port of legacy {@code OrganizationScopeService.resolve}: super
 * admins, approvers and the system users get the request unchanged; staff, branch admins and mid-office users only
 * their assigned branches ({@link ReportOwners#ALL_AGENCIES} as a branch = all of them) and the agencies of those
 * branches; anyone else, or a request with nothing of theirs, is 403.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportScopeService {

    public static final String NOT_AUTHORIZED = "You are not authorized to access data for the selected branch or agency.";

    private static final int APPROVER = 2;
    private static final int SYSTEM = 5;
    private static final int FACT_SYSTEM = 9;
    private static final Set<Integer> FULL_ACCESS = Set.of(UserType.SUPER_ADMIN, APPROVER, SYSTEM, FACT_SYSTEM);
    private static final Set<Integer> BRANCH_RESTRICTED = Set.of(UserType.STAFF_USER, UserType.BRANCH_ADMIN,
            UserType.MIDOFFICE_ADMIN, UserType.MIDOFFICE_STAFF);

    private final ReportScopeRepository repository;

    public ReportOwners resolve(AdminSessionUser user, List<Integer> branchIds, List<Integer> agencyIds) {
        ReportOwners requested = ReportOwners.of(branchIds, agencyIds);
        int type = user.getUserType();
        if (FULL_ACCESS.contains(type)) {
            return requested;
        }
        if (!BRANCH_RESTRICTED.contains(type)) {
            throw deny(user, "user type has no branch access");
        }
        if (requested.branchIds().isEmpty()) {
            throw deny(user, "no branch requested");
        }
        List<Integer> assigned = repository.findAssignedBranches(user.getUserId());
        List<Integer> branches = requested.branchIds().contains(ReportOwners.ALL_AGENCIES) ? assigned
                : requested.branchIds().stream().filter(assigned::contains).distinct().toList();
        if (branches.isEmpty()) {
            throw deny(user, "no requested branch is assigned to the user");
        }
        if (requested.agencyIds().contains(ReportOwners.ALL_AGENCIES)) {
            return new ReportOwners(branches, List.of(ReportOwners.ALL_AGENCIES));
        }
        if (requested.agencyIds().isEmpty()) {
            return new ReportOwners(branches, List.of());
        }
        List<Integer> underBranches = repository.findAgenciesOf(branches);
        List<Integer> agencies = requested.agencyIds().stream().filter(underBranches::contains).distinct().toList();
        if (agencies.isEmpty()) {
            throw deny(user, "no requested agency belongs to the user's branches");
        }
        return new ReportOwners(branches, agencies);
    }

    private static ForbiddenException deny(AdminSessionUser user, String reason) {
        log.warn("[ReportScopeService][resolve] user={} type={} denied: {}", user.getUserId(), user.getUserType(), reason);
        return new ForbiddenException(NOT_AUTHORIZED);
    }
}
