package com.odeysys.admin.agent.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One line of the agent search. {@code position} is "Admin", "Agent" or "Agency Owner", {@code creditLimit} 0 weekly,
 * 1 monthly, 2 anything else; {@code docId} is always empty, as in legacy.
 */
@JsonPropertyOrder({"agentId", "agentName", "contactNo", "emailId", "dateJoining", "position", "status", "creditLimit",
        "targetAmount", "docId", "address"})
public record AgentRow(Integer agentId, String agentName, String contactNo, String emailId, String dateJoining,
                       String position, Integer status, Integer creditLimit, long targetAmount, String docId,
                       String address) {
}
