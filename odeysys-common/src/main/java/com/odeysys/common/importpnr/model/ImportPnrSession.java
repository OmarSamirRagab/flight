package com.odeysys.common.importpnr.model;

import com.odeysys.common.flight.model.ConfirmedFlight;

/**
 * An imported PNR between the search and the payment, kept on the server under its token. Legacy put it under an
 * ordinary flight token; it has its own store so the token cannot be used to book the flights a second time.
 *
 * @param flight       the priced flight, its owner and its passenger counts
 * @param pricingState the connector's own data of the last pricing
 * @param rechecked    import-pnr-pricing confirmed the price; only then it can be paid
 */
public record ImportPnrSession(ImportedPnr pnr, ConfirmedFlight flight, String pricingState, boolean rechecked) {
}
