package com.odeysys.admin.agency.model;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.staff.model.UserType;

/**
 * The agencies (and their agents) a logged-in user may see and change.
 *
 * @param branchesOfUserId only agencies of the branches this user is assigned to; null for any
 */
public record AgencyScope(Integer branchesOfUserId) {

    private static final int COMPANY_STAFF = 2;

    /** Super admins and company staff work for every branch. */
    public static AgencyScope of(AdminSessionUser user) {
        return switch (user.getUserType()) {
            case UserType.SUPER_ADMIN, COMPANY_STAFF -> new AgencyScope(null);
            default -> new AgencyScope(user.getUserId());
        };
    }
}
