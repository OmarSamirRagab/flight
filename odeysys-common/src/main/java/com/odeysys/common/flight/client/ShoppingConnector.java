package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SearchCodes;
import com.odeysys.common.flight.model.SupplierAccount;

import java.util.List;

/**
 * Flight search of one kind of supplier. Each connector exposes only the capabilities it has (shopping now;
 * pricing, ordering, ticketing and servicing are added as separate interfaces) instead of the ~60 default methods
 * of legacy {@code FlightService}.
 */
public interface ShoppingConnector {

    /** Short connector name stored in {@code SupplierOfferState.connector}. */
    String name();

    boolean supports(SupplierAccount account);

    /**
     * Searches one supplier account. Supplier errors are returned in the result, not thrown, so one failing
     * supplier does not fail the search.
     */
    Result search(SupplierAccount account, FlightSearchQuery query, Context context);

    /**
     * @param agencyCurrency prices are converted to it; @param correlationId sent to the supplier for tracing;
     * @param codes          deal and admin promo codes of the searched account ({@link SearchCodes#NONE} when none)
     */
    record Context(String agencyCurrency, String correlationId, SearchCodes codes) {
        public Context {
            codes = codes == null ? SearchCodes.NONE : codes;
        }

        public Context(String agencyCurrency, String correlationId) {
            this(agencyCurrency, correlationId, SearchCodes.NONE);
        }

        public Context withCodes(SearchCodes newCodes) {
            return new Context(agencyCurrency, correlationId, newCodes);
        }
    }

    record Result(List<FlightOffer> offers, String error) {
        public Result {
            offers = List.copyOf(offers);
        }

        public static Result failed(String error) {
            return new Result(List.of(), error);
        }
    }
}
