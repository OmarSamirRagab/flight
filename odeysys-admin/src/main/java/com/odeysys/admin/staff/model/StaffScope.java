package com.odeysys.admin.staff.model;

import com.odeysys.admin.auth.model.AdminSessionUser;

/**
 * The staff a logged-in user may see and change.
 *
 * @param groupsOfUserId only staff sharing a group with this user; null for any
 * @param userType       only staff of this type; null for any
 */
public record StaffScope(Integer groupsOfUserId, Integer userType) {

    /** Super admins see everybody; branch admins see branch staff and mid-office admins mid-office staff. */
    public static StaffScope of(AdminSessionUser user) {
        return switch (user.getUserType()) {
            case UserType.SUPER_ADMIN -> new StaffScope(null, null);
            case UserType.BRANCH_ADMIN -> new StaffScope(user.getUserId(), UserType.STAFF_USER);
            case UserType.MIDOFFICE_ADMIN -> new StaffScope(user.getUserId(), UserType.MIDOFFICE_STAFF);
            default -> new StaffScope(user.getUserId(), null);
        };
    }
}
