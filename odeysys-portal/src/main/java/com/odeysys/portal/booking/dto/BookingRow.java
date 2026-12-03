package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code SearchBookingResponse}; the two flags keep their {@code is} prefix on the wire. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"flightId", "orderId", "clientName", "bookingRef", "bookedBy", "orderDate", "total",
        "orderStatus", "bookingStatus", "vendorType", "lastTicketingDate", "isPayAndBookVisible",
        "isPayAndBookDisabled"})
public record BookingRow(Integer flightId, String orderId, String clientName, String bookingRef, String bookedBy,
                         String orderDate, float total, int orderStatus, int bookingStatus, int vendorType,
                         String lastTicketingDate,
                         @JsonProperty("isPayAndBookVisible") Boolean isPayAndBookVisible,
                         @JsonProperty("isPayAndBookDisabled") Boolean isPayAndBookDisabled) {
}
