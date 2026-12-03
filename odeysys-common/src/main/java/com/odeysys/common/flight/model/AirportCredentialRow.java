package com.odeysys.common.flight.model;

/**
 * One row of the airport supplier-credential white/blacklist ({@code TT_AIRPORT_DETAILS} left joined to
 * {@code TT_TS_AIRPORT_SUPPLIER_CREDENTIALS}).
 *
 * @param credentialId listed credential, null when the airport has no credential rows
 * @param caseType     0 no list, 1 whitelist, 2 blacklist; null when both flags are set (legacy crashed on it)
 */
public record AirportCredentialRow(String airportCode, Integer credentialId, Integer caseType) {
}
