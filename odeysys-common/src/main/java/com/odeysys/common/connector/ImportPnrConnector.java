package com.odeysys.common.connector;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.importpnr.model.ImportedPnr;

import java.math.BigDecimal;
import java.util.List;

/** Imports a PNR that was created outside this system: reads it and prices its flights. */
public interface ImportPnrConnector extends SupplierConnector {

    /** Read-only: the PNR must not be changed at the supplier. */
    Retrieval retrieve(SupplierAccount account, String pnr);

    /**
     * Prices every flight of the PNR afresh, in the classes it is booked in. Read-only.
     *
     * @param request what the price is compared with and converted to
     */
    Pricing price(SupplierAccount account, ImportedPnr pnr, PriceRequest request);

    sealed interface Retrieval {

        record Found(ImportedPnr pnr) implements Retrieval {}

        /** @param message for the agent */
        record Failed(String message) implements Retrieval {}
    }

    /**
     * @param rate      exchange rate from the account's currency to {@code currency}
     * @param heldTotal the total shown before in {@code currency}, null on the first pricing
     */
    record PriceRequest(String currency, BigDecimal rate, BigDecimal heldTotal) {}

    sealed interface Pricing {

        /**
         * @param offer      the whole PNR as one offer in the requested currency, without agency prices
         * @param fareBases  fare basis codes, for the pricing rules
         * @param dealCode   the account code the fare was priced with, or null
         * @param negotiated the supplier marks the fare as negotiated
         * @param state      the connector's own data, opaque to everyone else
         */
        record Priced(FlightOffer offer, List<String> fareBases, String dealCode, boolean negotiated, String state)
                implements Pricing {}

        /** @param message for the agent */
        record Failed(String message) implements Pricing {}
    }
}
