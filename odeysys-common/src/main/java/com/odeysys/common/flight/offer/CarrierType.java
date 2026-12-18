package com.odeysys.common.flight.offer;

import com.fasterxml.jackson.annotation.JsonInclude;

public record CarrierType(String code, String name,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String flightNumber) {
}
