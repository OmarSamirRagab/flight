package com.odeysys.admin.logindetails.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Which logins (legacy {@code AgentLoginDetailsReq}).
 *
 * @param duration            0 today, 1 from {@code startDate} to {@code endDate} (MM/dd/yyyy)
 * @param type                0 the number of logins per agent, 1 every login
 * @param agencyIds           group ids; every agency of the user when empty
 * @param agentIds            user ids; every agent of those agencies when empty
 * @param allAgenciesSelected ignores {@code agencyIds}
 * @param allAgentsSelected   ignores {@code agentIds}
 */
public record LoginDetailsRequest(
        @NotNull
        @Min(value = 0, message = "Duration period should be either 0 (today) or 1 (date-range)")
        @Max(value = 1, message = "Duration period should be either 0 (today) or 1 (date-range)")
        Integer duration,
        @NotNull
        @Min(value = 0, message = "Type should be either 0 (SUMMARY) or 1 (DETAILED)")
        @Max(value = 1, message = "Type should be either 0 (SUMMARY) or 1 (DETAILED)")
        Integer type,
        String startDate, String endDate, List<Integer> agencyIds, List<Integer> agentIds, boolean allAgenciesSelected,
        boolean allAgentsSelected, Integer size, Integer page) {
}
