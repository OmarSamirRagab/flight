package com.odeysys.portal.booking.search;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Bodies of the my-bookings endpoints; JSON identical to the legacy DTOs. */
public final class BookingSearchDtos {

    private BookingSearchDtos() {
    }

    /** Legacy {@code BookingStatusResponse}. */
    @JsonPropertyOrder({"id", "name"})
    public record StatusOption(int id, String name) {
    }

    /** Legacy {@code SearchBookingRequest}; dates are {@code yyyy-MM-dd}. {@code agencyId} is ignored (session). */
    public record SearchRequest(String agencyId, String orderId, String bookingRef, String airlinePNR, String gdsPnr,
                                String paxFirstName, String paxLastName, String startDate, String endDate,
                                String invoiceNo, String clientName, String clientEmail, Integer bookingStatus,
                                String ticketNo, Integer agencyBookingStatus, String customerProfileId,
                                String travelDate, String searchAction) {
    }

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
}
