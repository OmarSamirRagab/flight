package com.odeysys.admin.logindetails.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The logins of one agent ({@code noOfLogin}), or one login (the date, time and address). The page builds its columns from
 * the fields that are there, so the others are left out.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LoginDetails(String agencyName, String agencyCode, String agencyStaff, String loginDate, String loginTime,
                           Long noOfLogin, String ipAddress) {
}
