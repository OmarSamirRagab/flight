package com.odeysys.admin.topup.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.staff.model.UserType;

/** Whose top-ups a user works on. */
final class TopUpScope {

    private TopUpScope() {
    }

    /** Null for super admins; everyone else, company staff too, only for the branches they are assigned to, as in legacy. */
    static Integer branchesOfUserId(AdminSessionUser user) {
        return user.getUserType() == UserType.SUPER_ADMIN ? null : (Integer) user.getUserId();
    }
}
