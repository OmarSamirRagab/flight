package com.odeysys.common.flight.model;

import java.util.Map;
import java.util.Optional;

/**
 * One supplier credential (PCC) an agency searches with: legacy {@code SupplierConfigModal} without the card data
 * it also carried. Built per request and never stored in the session; {@link #toString()} hides the credentials.
 *
 * @param credentials decrypted credential fields by {@code TT_TS_SUPPLIER_CREDENTIAL_FIELDS.CREDENTIAL_FIELD_NAME}
 * @param searchLimit maximum offers kept from this credential (cheapest first), 0 = no limit
 * @param currency    the credential's currency code ({@code TT_TS_SUPPLIER_CREDENTIAL.CURRENCY_ID}), may be null
 * @param pccClassification {@code TT_TS_SUPPLIER_CREDENTIAL.PCC_CLASSIFICATION}: 1 search only, 2 both, else not for search
 * @param fareConfirmConnectTimeoutMs {@code FARE_CONFIRM_AFTER_SEARCH_CONNECTION_TIMEOUT}, the default when the column is null or 0
 * @param fareConfirmReadTimeoutMs    {@code FARE_CONFIRM_AFTER_SEARCH_READ_TIMEOUT}, the default when the column is null or 0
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
        Map<String, String> credentials,
        Integer pccClassification,
        int fareConfirmConnectTimeoutMs,
        int fareConfirmReadTimeoutMs) {

    public SupplierAccount {
        credentials = Map.copyOf(credentials);
    }

    /** Fare confirmation with the search timeouts (tests). */
    public SupplierAccount(int supplierId, String supplierName, Integer supplierType, int credentialId,
                           String credentialName, String currency, int searchLimit, int connectTimeoutMs,
                           int readTimeoutMs, Map<String, String> credentials, Integer pccClassification) {
        this(supplierId, supplierName, supplierType, credentialId, credentialName, currency, searchLimit,
                connectTimeoutMs, readTimeoutMs, credentials, pccClassification, connectTimeoutMs, readTimeoutMs);
    }

    /** Without a PCC classification (tests, upsell). */
    public SupplierAccount(int supplierId, String supplierName, Integer supplierType, int credentialId,
                           String credentialName, String currency, int searchLimit, int connectTimeoutMs,
                           int readTimeoutMs, Map<String, String> credentials) {
        this(supplierId, supplierName, supplierType, credentialId, credentialName, currency, searchLimit,
                connectTimeoutMs, readTimeoutMs, credentials, null);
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
