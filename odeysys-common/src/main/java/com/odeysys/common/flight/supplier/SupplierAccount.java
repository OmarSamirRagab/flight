package com.odeysys.common.flight.supplier;

import java.util.Map;
import java.util.Optional;

/**
 * One supplier credential (PCC) an agency searches with: legacy {@code SupplierConfigModal} without the card data
 * it also carried. Built per request and never stored in the session; {@link #toString()} hides the credentials.
 *
 * @param credentials decrypted credential fields by {@code TT_TS_SUPPLIER_CREDENTIAL_FIELDS.CREDENTIAL_FIELD_NAME}
 * @param searchLimit maximum offers kept from this credential (cheapest first), 0 = no limit
 * @param currency    the credential's currency code ({@code TT_TS_SUPPLIER_CREDENTIAL.CURRENCY_ID}), may be null
 */
public record SupplierAccount(
        int supplierId,
        String supplierName,
        Integer supplierType,
        int credentialId,
        String credentialName,
        String currency,
        int searchLimit,
        int connectTimeoutMs,
        int readTimeoutMs,
        Map<String, String> credentials) {

    public SupplierAccount {
        credentials = Map.copyOf(credentials);
    }

    public Optional<String> credential(String fieldName) {
        return Optional.ofNullable(credentials.get(fieldName)).filter(value -> !value.isBlank());
    }

    @Override
    public String toString() {
        return "SupplierAccount[supplier=" + supplierName + ", credentialId=" + credentialId
                + ", fields=" + credentials.keySet() + "]";
    }
}
