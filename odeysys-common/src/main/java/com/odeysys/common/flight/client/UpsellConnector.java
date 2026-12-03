package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;

/** Branded fares / upsell: other fare families of an offer from a search (legacy {@code upselling} service). */
public interface UpsellConnector {

    /** Legacy {@code SupplierSettings.isUpSellingAllowed} for the supplier. */
    boolean supportsUpsell(SupplierAccount account);

    /** Errors come back in the result, as for search. */
    ShoppingConnector.Result upsell(SupplierAccount account, FlightSearchQuery query, SupplierOfferState offer,
                                    ShoppingConnector.Context context);
}
