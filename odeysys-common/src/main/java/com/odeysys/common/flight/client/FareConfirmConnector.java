package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;

/** Fare confirmation: the supplier re-prices one offer of a search before booking (legacy {@code fareConfirmation}). */
public interface FareConfirmConnector {

    boolean supportsFareConfirm(SupplierAccount account);

    /**
     * Confirms one offer. Supplier errors, timeouts and answers that cannot be mapped come back in the result.
     *
     * @param offer the supplier state of the searched offer
     */
    Confirmation fareConfirm(SupplierAccount account, FlightSearchQuery query, SupplierOfferState offer,
                       ShoppingConnector.Context context);

    /**
     * @param offer                 the confirmed offer, not priced; its state keeps the search response id and has the
     *                              confirmed offer id
     * @param fareConfirmResponseId supplier fare-confirm response id
     * @param confirmedOfferId      supplier offer id after confirmation
     * @param error                 why the offer cannot be confirmed (for the log only), else null
     */
    record Confirmation(FlightOffer offer, String fareConfirmResponseId, String confirmedOfferId,
                        ConfirmedOfferFlags flags, String error) {

        public static Confirmation failed(String error) {
            return new Confirmation(null, null, null, ConfirmedOfferFlags.NONE, error);
        }
    }
}
