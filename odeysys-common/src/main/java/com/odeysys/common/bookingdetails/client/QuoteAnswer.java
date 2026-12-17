package com.odeysys.common.bookingdetails.client;

import java.math.BigDecimal;
import java.util.List;

/**
 * A supplier's refund quote in its own currency, or why there is none ({@code error} set, everything else null).
 *
 * @param errorStatus HTTP status the legacy endpoint answered the error with
 */
public record QuoteAnswer(String providerId, String actionType, String refundToken, BigDecimal original,
                          BigDecimal moneyBack, BigDecimal penalty, List<PassengerQuote> passengers, String expiresAt,
                          String error, int errorStatus) {

    /** @param passengerNo 0 when the supplier names only the ticket */
    public record PassengerQuote(int passengerNo, String ticketNumber, BigDecimal original, BigDecimal refund,
                                 BigDecimal penalty) {}

    static QuoteAnswer failed(int status, String error) {
        return new QuoteAnswer(null, null, null, null, null, null, List.of(), null, error, status);
    }

    public boolean isFailed() {
        return error != null;
    }
}
