package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Accepted for compatibility; legacy did not apply them to NDC suppliers either (see README). */
public record Filters(@JsonProperty("isNearByAirport") boolean isNearByAirport,
                      @JsonProperty("isBaggageFareOnly") boolean isBaggageFareOnly,
                      @JsonProperty("isUpSelling") boolean isUpSelling,
                      @JsonProperty("isNonStop") boolean isNonStop,
                      @JsonProperty("isExcludeLcc") boolean isExcludeLcc,
                      String allianceAirline,
                      @JsonProperty("preferAirlines") List<PreferredAirline> preferredAirline) {
}
