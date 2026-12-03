package com.odeysys.portal.setting.agent.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"userId", "agentName"})
public record StaffMember(int userId, String agentName) {
}
