package com.odeysys.common.reissue.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** core-services' reissue wire models (ttesb-tt {@code models/primarytypes/reissue}). */
public final class ReissueWire {

    private ReissueWire() {
    }

    /** Legacy {@code ExchangeEligibilityRequest}. */
    public record EligibilityRequest(String supplier, String credential, String pnr, String passengerLastName,
                                     String bookingToken) {}

    /** Legacy {@code ExchangeEligibilityResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EligibilityResponse(@JsonProperty("isChangeable") boolean changeable,
                                      @JsonProperty("isAllSegmentsRequired") boolean allSegmentsRequired,
                                      @JsonProperty("isAllPassengersRequired") boolean allPassengersRequired,
                                      String responseId) {}
}
