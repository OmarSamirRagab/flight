package com.odeysys.common.flight.offer;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

public record PriceDetailsType(Money totalTaxAndFeesAmount, Money totalBaseAmount, Money discountAmount,
                               Money serviceChargeAmount, Money totalWithoutRuleEngineAmount,
                               Money totalWithDiscountAmount, Money totalWithServiceChargeAmount,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Money bundleServiceChargeAmount,
                               Money totalOfferAmount, Money totalOfferAmountRoundedUp,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Money onFlyMarkupAmount,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Object discountOffer,
                               @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Object> includedServices) {
}
