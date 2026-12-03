package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code FlightReportResponse}. */
@JsonPropertyOrder({"ticketedFlights", "pendingFlights", "totalFlights"})
public record FlightReportResponse(long ticketedFlights, long pendingFlights, long totalFlights) {
}
