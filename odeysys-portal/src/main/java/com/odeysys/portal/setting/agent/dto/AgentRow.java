package com.odeysys.portal.setting.agent.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One row of the staff list (legacy {@code SearchAgentResponse}). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "name", "phone", "email", "dateJoining", "position", "address", "status"})
public record AgentRow(int id, String name, String phone, String email, String dateJoining, int position,
                       String address, int status) {
}
