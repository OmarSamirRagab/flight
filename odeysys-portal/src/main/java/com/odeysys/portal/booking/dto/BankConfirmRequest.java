package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * {@code POST /v2/booking/bank/confirm} body (legacy {@code BankConfirmRequest}).
 *
 * @param txnref          the payment's transaction id
 * @param resultIndicator the bank's proof that the payment was completed
 * @param sessionVersion  sent by the bank, not used (legacy only passed it on)
 * @param pgName          {@code BANQUE MISR} or {@code CREDIT AGRICOLE}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BankConfirmRequest(String txnref, String resultIndicator, String sessionVersion, String pgName) {
}
