package com.odeysys.common.flight.offer;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Collection;

public record PassengerFareBreakdown(String typeCode, int numberOfPassengers, Money totalTaxesAndFeesAmount,
                                     Money totalBaseAmount, Money totalBaseWithDiscountAmount,
                                     Money discountAmount, Money serviceChargeAmount,
                                     @JsonInclude(JsonInclude.Include.NON_NULL) TaxType changeFees,
                                     @JsonInclude(JsonInclude.Include.NON_NULL) TaxType cancelFees,
                                     Collection<SegmentDetailsType> segmentDetails) {
}
