package com.odeysys.admin.booking.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One order of the booking search; legacy {@code BookingSearchRes}.
 *
 * @param bookedBy the login name, without the agency code of an agent
 * @param lockedBy first name of who last took or released the lock, whatever {@code lockStatus} (1 = locked) is
 */
@JsonPropertyOrder({"orderId", "branchName", "agencyName", "clientName", "bookingDate", "bookedBy", "lockStatus", "lockedBy",
        "isLocked"})
public record BookingSearchRow(String orderId, String branchName, String agencyName, String clientName, String bookingDate,
                               String bookedBy, Integer lockStatus, String lockedBy) {

    /** As legacy, true for a released order too; use {@code lockStatus}. */
    @JsonProperty("isLocked")
    public boolean hasLockHolder() {
        return lockedBy != null && !lockedBy.isBlank();
    }
}
