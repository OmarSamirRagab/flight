package com.odeysys.portal.setting.agent;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

/** Bodies of {@code /v2/setting/travel_agent}; JSON identical to the legacy DTOs. */
public final class TravelAgentDtos {

    private TravelAgentDtos() {
    }

    /** One row of the staff list (legacy {@code SearchAgentResponse}). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "name", "phone", "email", "dateJoining", "position", "address", "status"})
    public record AgentRow(int id, String name, String phone, String email, String dateJoining, int position,
                           String address, int status) {
    }

    /** Monthly credit limit of an agent. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"amount", "month", "year"})
    public record CreditLimit(BigInteger amount, Integer month, Integer year) {
    }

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

    /** One agent (legacy {@code TravelAgentResponse}); {@code docIds} holds stored paths, null when none. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"name", "phones", "emails", "dateJoining", "position", "address", "creditLimit",
            "agentCreditLimitList", "docIds"})
    public record AgentResponse(String name, List<String> phones, List<String> emails, String dateJoining,
                                int position, String address, BigDecimal creditLimit,
                                List<CreditLimit> agentCreditLimitList, List<String> docIds) {
    }

    public record StatusRequest(Integer status) {
    }
}
