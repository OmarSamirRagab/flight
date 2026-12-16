package com.odeysys.portal.booking.dto;

import com.odeysys.common.flight.dto.ServiceQuote;

/** {@code GET /v2/booking/bundles} (legacy {@code FlightBundleDto}). */
public record BundlesResponse(ServiceQuote.Bundles bundles, String currency) {
}
