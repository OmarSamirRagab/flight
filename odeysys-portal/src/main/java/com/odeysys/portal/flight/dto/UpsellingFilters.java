package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record UpsellingFilters(@JsonProperty("isBaggageFareOnly") boolean isBaggageFareOnly) {
}
