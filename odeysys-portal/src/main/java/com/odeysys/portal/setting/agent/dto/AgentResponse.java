package com.odeysys.portal.setting.agent.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;
import java.util.List;

/** One agent (legacy {@code TravelAgentResponse}); {@code docIds} holds stored paths, null when none. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"name", "phones", "emails", "dateJoining", "position", "address", "creditLimit",
        "agentCreditLimitList", "docIds"})
public record AgentResponse(String name, List<String> phones, List<String> emails, String dateJoining,
                            int position, String address, BigDecimal creditLimit,
                            List<CreditLimit> agentCreditLimitList, List<String> docIds) {
}
