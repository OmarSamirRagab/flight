package com.odeysys.portal.booking.dto;

/** Legacy {@code SearchImportPnrRequestPortal}: the airline PNR and the agency PCC it was booked with. */
public record SearchPnrRequest(String pnr, Integer pccId) {
}
