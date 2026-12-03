package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

public record OfferProperties(String supplierName, String refundableInfo, boolean multiCarrier,
                              @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean umrahSupported,
                              @JsonInclude(JsonInclude.Include.NON_NULL) String refundability,
                              Boolean refundable, Boolean withBaggage, Integer supplierType, boolean sponsored) {
}
