package com.odeysys.common.flight.model;

/**
 * What the supplier says about a confirmed offer (NDC integration service V2 {@code selectedOffer} flags, legacy
 * {@code ndcintegration.v2.models.sharedtypes.OfferType}). V1 suppliers and branded fares have {@link #NONE}.
 */
public record ConfirmedOfferFlags(
        boolean haveBundles,
        boolean canBeHeld,
        boolean dealCodeApplied,
        String appliedDealCode,
        boolean promoted,
        String appliedPromotionCode,
        boolean ancillaryRequired,
        boolean offerHasAncillary,
        boolean baggageRequired,
        boolean mealRequired,
        boolean seatMapRequired,
        boolean offerHasSeat) {

    public static final ConfirmedOfferFlags NONE = new ConfirmedOfferFlags(false, false, false, null, false, null,
            false, false, false, false, false, false);
}
