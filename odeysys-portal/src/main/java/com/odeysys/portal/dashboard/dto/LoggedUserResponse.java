package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** {@code GET /v2/dashboard/userDetails}; same JSON as legacy {@code LoggedUserResponse} (nulls written). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"userId", "userName", "name", "email", "userType", "agentType", "agentId", "agencyName",
        "agencyCode", "phoneNumber", "path", "transferPnr", "importPnr", "nativeCommand"})
public record LoggedUserResponse(
        Integer userId,
        String userName,
        String name,
        String email,
        Integer userType,
        Integer agentType,
        Integer agentId,
        String agencyName,
        String agencyCode,
        String phoneNumber,
        String path,
        boolean transferPnr,
        boolean importPnr,
        boolean nativeCommand) {
}
