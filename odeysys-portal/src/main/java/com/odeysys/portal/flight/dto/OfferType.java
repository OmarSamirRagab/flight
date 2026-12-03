package com.odeysys.portal.flight.dto;

import java.util.Collection;

/** {@code metadata} is never written (legacy omitted it when null). */
public record OfferType(Collection<String> journeyReferenceIds,
                        Collection<PassengerFareBreakdown> passengerFareBreakdowns, PriceDetailsType priceDetails,
                        OfferProperties properties) {
}
