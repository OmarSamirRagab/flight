package com.odeysys.portal.flight.dto;

/** Only the offer id (the key of {@code selectedOffer.offers}) is used; the rest is the browser's copy. */
public record UpsellingRequest(SelectedOffer selectedOffer, UpsellingFilters filters) {
}
