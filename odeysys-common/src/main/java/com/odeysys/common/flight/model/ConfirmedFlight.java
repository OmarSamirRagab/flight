package com.odeysys.common.flight.model;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A fare-confirmed flight, kept on the server under its flight token until booking (replaces the legacy JWT flight
 * token and its cached {@code FlightOption}).
 *
 * @param fareMismatch          the supplier total changed between search and confirmation (legacy
 *                              {@code currentPrice != oldPrice} of the supplier answer); false for branded fares
 * @param bookingCycleId        the supplier search response id (legacy {@code bookingCycleUUID} / trace id), or a
 *                              random id when the offer had none
 * @param agentMarkup           the agent's on-the-fly markup, agency currency, never negative
 * @param offer                 the confirmed offer, priced; its {@link SupplierOfferState} keeps the search response id
 * @param fareConfirmResponseId supplier fare-confirm response id (booking sends it as {@code fareConfirmResponseId})
 * @param confirmedOfferId      supplier offer id after confirmation (booking sends it as {@code selectedOfferId})
 * @param upsell                the offer came from branded fares: the supplier was not called again
 */
public record ConfirmedFlight(
        int userId,
        String agencyCode,
        TripType tripType,
        boolean fareMismatch,
        String bookingCycleId,
        BigDecimal agentMarkup,
        FlightSearchQuery query,
        FlightOffer offer,
        String fareConfirmResponseId,
        String confirmedOfferId,
        ConfirmedOfferFlags flags,
        boolean upsell,
        Instant createdAt) {
}
