package com.odeysys.common.flight.offer;

import java.util.Collection;

/** {@code metadata} is never written (legacy omitted it when null). */
public record OfferType(Collection<String> journeyReferenceIds,
                        Collection<PassengerFareBreakdown> passengerFareBreakdowns, PriceDetailsType priceDetails,
                        OfferProperties properties) {
}
