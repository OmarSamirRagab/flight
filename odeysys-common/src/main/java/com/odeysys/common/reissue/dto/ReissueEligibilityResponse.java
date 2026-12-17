package com.odeysys.common.reissue.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Legacy {@code ReissueEligibilityResponseDto}: always a 200, also when the booking is not reissuable (then only
 * {@code offerReissuable} and {@code reason}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReissueEligibilityResponse(boolean offerReissuable, String reason, Integer tripType,
                                         JourneysDetails journeysDetails, PassengersDetails passengersDetails,
                                         String metadata) {

    public static ReissueEligibilityResponse notReissuable(String reason) {
        return new ReissueEligibilityResponse(false, reason, null, null, null, null);
    }

    /** @param date first departure, dd-MM-yyyy */
    public record Journey(Integer sequence, String origin, String destination, Integer cabinClass, String date) {}

    public record JourneysDetails(boolean allJourneysRequired, List<Journey> journeys) {}

    /** @param type 0 adult, 1 child, 2 infant; @param assignedTo an infant's adult */
    public record Passenger(Integer sequence, String fullName, Integer type, boolean reissuable, String ticketNumber,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Integer assignedTo) {}

    public record PassengersDetails(boolean allPassengersRequired, List<Passenger> passengers) {}
}
