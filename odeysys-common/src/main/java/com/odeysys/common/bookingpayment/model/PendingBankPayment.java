package com.odeysys.common.bookingpayment.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * A booking waiting for its bank payment, kept on the server by transaction id while the customer is at the bank
 * (legacy kept the same beans in the HTTP session). The confirmation reads every amount and id from here and from the
 * database, never from the browser.
 *
 * @param flow        which {@link com.odeysys.common.bookingpayment.client.BankTicketing} issues the tickets
 * @param payload     that flow's own JSON
 * @param tripHashes  per passenger, taken again before the supplier is called; empty when the flow has none
 * @param agentMarkup the on-the-fly markup the card pays and the agency gets back, 0 when none
 */
public record PendingBankPayment(String flow, String payload, Payer payer, StartedPayment payment,
                                 List<String> tripHashes, BigDecimal agentMarkup) {

    public PendingBankPayment {
        tripHashes = tripHashes == null ? List.of() : List.copyOf(tripHashes);
    }

    /** Without the payload: it holds passenger documents. */
    @Override
    public String toString() {
        return "PendingBankPayment[flow=" + flow + ", transaction=" + payment.transactionId() + "]";
    }
}
