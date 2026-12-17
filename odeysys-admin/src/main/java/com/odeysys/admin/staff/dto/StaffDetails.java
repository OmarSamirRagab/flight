package com.odeysys.admin.staff.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** One staff member for the edit page (legacy {@code GetStaffByIdRes}). */
@JsonPropertyOrder({"userType", "operatingCountryIds", "branchIds", "departmentIds", "designationId", "roleIds",
        "employeeName", "employeeEmail", "importPnrOption", "employeePhone", "secondaryPhoneNumber", "isUndercut",
        "isUndercutBelowNetPrice", "userName", "approverList", "approvalStatus", "remarks"})
public record StaffDetails(Integer userType, List<Integer> operatingCountryIds, List<Integer> branchIds,
                           List<Integer> departmentIds, Integer designationId, List<Integer> roleIds,
                           String employeeName, String employeeEmail, Boolean importPnrOption, String employeePhone,
                           String secondaryPhoneNumber, Boolean isUndercut, Boolean isUndercutBelowNetPrice,
                           String userName, Integer approverList, Integer approvalStatus, String remarks) {

    /** Legacy answered 200 with every field null for an unknown staff member. */
    public static final StaffDetails UNKNOWN = new StaffDetails(null, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, null, null);
}
