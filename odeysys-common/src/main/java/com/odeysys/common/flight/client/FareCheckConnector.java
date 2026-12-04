package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SupplierAccount;

/**
 * Fare recheck with the supplier before booking (legacy {@code NDCFareCheckAncillariesOperation}, NDC integration
 * service V2 {@code POST {NDC_URL}/api/v2/Ancillary/FareCheck}): the supplier re-prices the confirmed offer together
 * with the selected ancillaries.
 * <p>
 * Not implemented yet: legacy called it only when the ssr-quote step had set {@code fareCheckAncillariesRequired},
 * and bundles, ancillaries and seats are not ported. {@code FareRecheckService} prices the stored offer again without
 * the supplier until then.
 */
public interface FareCheckConnector {

    boolean supportsFareCheck(SupplierAccount account);

    /**
     * @param flight the confirmed flight (offer state, current response id, selected extras once they are ported)
     * @return the re-priced offer, not priced by the agency rules, or {@link FareCheck#failed(String)}
     */
    FareCheck fareCheck(SupplierAccount account, ConfirmedFlight flight, String correlationId);

    /**
     * @param offer      the supplier's offer after the check, null on failure
     * @param responseId the supplier response id to continue from
     * @param error      why the check failed (for the log only), else null
     */
    record FareCheck(FlightOffer offer, String responseId, String error) {

        public static FareCheck failed(String error) {
            return new FareCheck(null, null, error);
        }
    }
}
