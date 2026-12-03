package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

public record CarrierType(String code, String name,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String flightNumber) {
}
