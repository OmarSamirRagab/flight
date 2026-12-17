package com.odeysys.admin.staff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * A new or changed staff member (legacy {@code StaffDto}). {@code approvalStatus} and {@code remarks} are required on
 * an update and ignored for a new one. Phones are {@code code-number}.
 */
public record StaffRequest(@NotNull Integer userType,
                           @NotEmpty List<@NotNull Integer> operatingCountryIds,
                           @NotEmpty List<@NotNull Integer> branchIds,
                           @NotNull List<@NotNull Integer> departmentIds,
                           List<Integer> roleIds,
                           @NotBlank String employeeName,
                           @NotNull @Pattern(regexp = StaffRequest.EMAIL, message = "Invalid email format") String employeeEmail,
                           Boolean importPnrOption,
                           @NotNull String employeePhone,
                           String secondaryPhoneNumber,
                           Boolean isUndercut,
                           Boolean isUndercutBelowNetPrice,
                           @NotBlank String userName,
                           Integer approverList,
                           Integer approvalStatus,
                           String remarks) {

    /** Legacy {@code InputValidation.EMAIL_REGEX}. */
    public static final String EMAIL =
            "^[_A-Za-z0-9-\\+]+(\\.[_A-Za-z0-9-]+)*@[A-Za-z0-9-]+(\\.[A-Za-z0-9]+)*(\\.[A-Za-z]{2,})$";
}
