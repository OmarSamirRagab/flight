package com.odeysys.common.flight.model;

/** A route rule of a supplier credential ({@code TT_TS_SUPPLIER_CREDENTIAL_ROUTES}); codes as stored. */
public record CredentialRouteRule(int credentialId, boolean blacklist, String origin, String destination) {
}
