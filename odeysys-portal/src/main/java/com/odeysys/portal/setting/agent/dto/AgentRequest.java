package com.odeysys.portal.setting.agent.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.math.BigDecimal;
import java.util.List;

/**
 * Create / update body (legacy {@code TravelAgentRequest}). {@code dateJoining} is {@code MM/dd/yyyy};
 * phones are {@code code-number}. {@code orgCode} and {@code orgId} are accepted but ignored: the agency is the
 * logged-in user's (legacy built the login name from the client's {@code orgCode}).
 */
public record AgentRequest(String name, String orgCode, Integer orgId, List<String> phones, List<String> emails,
                           String dateJoining, Integer position, String address,
                           @Min(0) @Max(100) BigDecimal creditLimit, List<CreditLimit> agentCreditLimitList,
                           List<String> docIds) {
}
