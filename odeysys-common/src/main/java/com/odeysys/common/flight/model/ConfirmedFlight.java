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
 * @param currentOfferId        supplier offer id of the latest passenger step (add-pax), null until one ran
 * @param currentResponseId     supplier response id of the latest passenger step (add-pax), null until one ran
 * @param fareCheckRequired     the supplier wants the fare checked with the chosen extras before booking (ssr-quote,
 *                              legacy {@code FlightOption.fareCheckAncillariesRequired})
 * @param checkedExtras         the extras the supplier confirmed in the last fare check, at its prices; null when there
 *                              was none since the latest passenger step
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
        Instant createdAt,
        String currentOfferId,
        String currentResponseId,
        boolean fareCheckRequired,
        SelectedExtras checkedExtras) {

    /** A flight right after fare confirmation: no passenger step yet. */
    public ConfirmedFlight(int userId, String agencyCode, TripType tripType, boolean fareMismatch, String bookingCycleId,
                           BigDecimal agentMarkup, FlightSearchQuery query, FlightOffer offer,
                           String fareConfirmResponseId, String confirmedOfferId, ConfirmedOfferFlags flags,
                           boolean upsell, Instant createdAt) {
        this(userId, agencyCode, tripType, fareMismatch, bookingCycleId, agentMarkup, query, offer,
                fareConfirmResponseId, confirmedOfferId, flags, upsell, createdAt, null, null, false, null);
    }

    /**
     * The supplier response id the next passenger step continues from: the latest add-pax answer, else the
     * fare-confirm response id (legacy {@code FlightOption.responseID}, which add-pax overwrote).
     */
    public String currentResponseIdOrConfirmed() {
        return currentResponseId != null ? currentResponseId : fareConfirmResponseId;
    }

    /** The same flight with the offer identity of the latest passenger step; earlier checked extras no longer count. */
    public ConfirmedFlight withCurrentIdentity(String newOfferId, String newResponseId) {
        return new ConfirmedFlight(userId, agencyCode, tripType, fareMismatch, bookingCycleId, agentMarkup, query,
                offer, fareConfirmResponseId, confirmedOfferId, flags, upsell, createdAt, newOfferId, newResponseId,
                fareCheckRequired, null);
    }

    /** The same with the ids a later step answered; an empty one keeps the latest known id (legacy {@code firstNonEmpty}). */
    public ConfirmedFlight withNewerIdentity(String newOfferId, String newResponseId) {
        return withCurrentIdentity(newOfferId == null || newOfferId.isEmpty() ? currentOfferId : newOfferId,
                newResponseId == null || newResponseId.isEmpty() ? currentResponseId : newResponseId);
    }

    /** The same flight with the supplier's answer whether extras need a fare check. */
    public ConfirmedFlight withFareCheckRequired(boolean required) {
        return new ConfirmedFlight(userId, agencyCode, tripType, fareMismatch, bookingCycleId, agentMarkup, query,
                offer, fareConfirmResponseId, confirmedOfferId, flags, upsell, createdAt, currentOfferId,
                currentResponseId, required, checkedExtras);
    }

    public ConfirmedFlight withCheckedExtras(SelectedExtras extras) {
        return new ConfirmedFlight(userId, agencyCode, tripType, fareMismatch, bookingCycleId, agentMarkup, query,
                offer, fareConfirmResponseId, confirmedOfferId, flags, upsell, createdAt, currentOfferId,
                currentResponseId, fareCheckRequired, extras);
    }

    /** The same flight with a re-priced offer (fare recheck); ids, markup and passenger-step identity are kept. */
    public ConfirmedFlight withOffer(FlightOffer newOffer) {
        return new ConfirmedFlight(userId, agencyCode, tripType, fareMismatch, bookingCycleId, agentMarkup, query,
                newOffer, fareConfirmResponseId, confirmedOfferId, flags, upsell, createdAt, currentOfferId,
                currentResponseId, fareCheckRequired, checkedExtras);
    }
}
