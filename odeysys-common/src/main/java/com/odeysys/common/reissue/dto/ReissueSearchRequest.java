package com.odeysys.common.reissue.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Legacy {@code ReissueSearchRequestDto}: one route per journey to change; the other journeys keep their flights.
 * Only the list sizes are bean-validated, as legacy's {@code @Valid}; {@code ReissueSearchValidator} checks the rest.
 *
 * @param metadata the eligibility answer's {@code metadata}, unchanged
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReissueSearchRequest(@Size(min = 1) List<Route> routes,
                                   @NotEmpty @Size(min = 1, max = 18) List<Integer> passengerSequences,
                                   String metadata) {

    /**
     * Legacy {@code ReissueRouteDto}; {@code journeySequence} was a primitive, so a missing one reads as 0.
     *
     * @param dateOfJourney dd-MM-yyyy; @param cabinClass 1 economy .. 4 first, absent for no preference
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Route(int journeySequence, String dateOfJourney, Integer cabinClass, List<String> rbd,
                        String origin, String destination) {}
}
