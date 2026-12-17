package com.odeysys.admin.staff.model;

import java.util.List;

/**
 * Checked values of a staff member, ready to be stored.
 *
 * @param roleIds       the first one goes to {@code TT_TS_USER_ROLES}, all of them to {@code TT_TS_USER_ROLE_MAP}
 * @param departmentIds only active and approved departments
 */
public record StaffData(int userType, String userName, String name, String email, String phone, String secondaryPhone,
                        Integer approverId, boolean importPnr, Boolean undercut, Boolean undercutBelowNetPrice,
                        List<Integer> countryIds, List<Integer> branchIds, List<Integer> departmentIds,
                        List<Integer> roleIds) {
}
