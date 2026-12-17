package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;

import java.util.Map;

/**
 * Fare recheck with the supplier before booking (legacy {@code NDCFareCheckAncillariesOperation}, NDC integration
 * service V2 {@code POST {NDC_URL}/api/v2/Ancillary/FareCheck}): the supplier re-prices the confirmed offer together
 * with the selected baggage, meals and seats. Called only when ssr-quote said so
 * ({@link ConfirmedFlight#fareCheckRequired()}) and something was selected.
 */
public interface FareCheckConnector {

    boolean supportsFareCheck(SupplierAccount account);

    /** @param flight the confirmed flight with the latest offer and response ids */
    AncillaryConnector.Answer<FareCheck> fareCheck(SupplierAccount account, ConfirmedFlight flight,
                                                   SelectedExtras extras, String agencyCurrency, String correlationId);

    /**
     * @param offer       the supplier's offer after the check without the extras, not priced by the agency rules
     * @param offerId     the supplier offer id to continue from
     * @param responseId  the supplier response id to continue from
     * @param extraPrices the confirmed prices of the extras, supplier currency
     * @param rate        supplier to agency currency
     */
    record FareCheck(FlightOffer offer, String offerId, String responseId, Map<ExtraKey, Double> extraPrices,
                     double rate) {
    }

    /** @param flightId segment or journey id; @param code service code or seat code */
    record ExtraKey(String passengerRefId, String flightId, String code) {
    }
}
