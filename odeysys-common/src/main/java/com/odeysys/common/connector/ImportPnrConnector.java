package com.odeysys.common.connector;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.importpnr.model.ImportedPnr;

import java.math.BigDecimal;
import java.util.List;

/** Imports a PNR that was created outside this system: reads it, prices its flights and tickets it. */
public interface ImportPnrConnector extends SupplierConnector {

    /** Read-only: the PNR must not be changed at the supplier. */
    Retrieval retrieve(SupplierAccount account, String pnr);

    /**
     * Prices every flight of the PNR afresh, in the classes it is booked in. Read-only.
     *
     * @param request what the price is compared with and converted to
     */
    Pricing price(SupplierAccount account, ImportedPnr pnr, PriceRequest request);

    /**
     * Tickets the PNR at the price it was last priced at. Called once, after the payment is secured; never retried.
     *
     * @return booked with one ticket per passenger ({@code passengerNo} is the position, from 1, in
     * {@link ImportedPnr#passengers}); failed only when it is certain that no ticket exists, also when the PNR or its
     * price changed; anything else is unknown
     */
    TicketOutcome issue(SupplierAccount account, TicketOrder order);

    /** @param pricingState {@link Pricing.Priced#state} of the price that is being paid */
    record TicketOrder(ImportedPnr pnr, String pricingState, Remarks remarks) {}

    /** What the PNR should say about its sale; only {@code bookingRef} is always there. */
    record Remarks(String bookingRef, String agencyCode, String agencyName, String agencyPhone) {}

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
