package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.LocalDate;

/** Dashboard bodies; JSON identical to the legacy DTOs in {@code v2.dashboard.dto}. */
public final class DashboardDtos {

    private DashboardDtos() {
    }

    /**
     * Legacy {@code FlightWalletResponse}. Its Lombok getters made the JSON names {@code currentOutstanding} and
     * {@code reachable}, after the three plain fields.
     */
    @JsonPropertyOrder({"wallet", "agencyCurrency", "blockCreditLimit", "currentOutstanding", "reachable"})
    public record WalletResponse(double wallet, String agencyCurrency, boolean blockCreditLimit,
                                 double currentOutstanding, boolean reachable) {
    }

    /** Legacy {@code FlightReportResponse}. */
    @JsonPropertyOrder({"ticketedFlights", "pendingFlights", "totalFlights"})
    public record FlightReportResponse(long ticketedFlights, long pendingFlights, long totalFlights) {
    }

    /**
     * Legacy {@code TaskListResponse}: dates are strings in {@code java.sql.Timestamp#toString()} form
     * ({@code 2026-12-05 00:00:00.0}); {@code date} is null when there is no due date.
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "date", "creationTime", "task"})
    public record TaskResponse(Integer id, String date, String creationTime, String task) {
    }

    /** Legacy {@code TaskListRequest}; {@code creationTime} is accepted but no longer trusted. */
    public record TaskRequest(Integer id,
                              @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd") LocalDate date,
                              @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd") LocalDate creationTime,
                              String task) {
    }

    /** Legacy {@code com.tt.ts.common.modal.ResponseMessageDto}. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record MessageResponse(String message) {
    }

    /** Legacy {@code KnowledgeBasePortalDto}; {@code viewStatus}: 0 new, 1 updated since viewed, 2 viewed. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "label", "url", "description", "viewStatus"})
    public record KnowledgeBaseItem(Integer id, String label, String url, String description, int viewStatus) {
    }
}
