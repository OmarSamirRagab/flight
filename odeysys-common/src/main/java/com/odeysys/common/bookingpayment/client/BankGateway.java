package com.odeysys.common.bookingpayment.client;

import com.odeysys.common.bookingpayment.model.PaymentMode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * A bank with a hosted card page that authorizes first and captures later (Mastercard gateway: Banque Misr, Credit
 * Agricole). Implemented by the app that owns the bank accounts. Methods never throw for a bank answer and never repeat
 * a capture or release; what is not certain is {@code UNKNOWN}.
 */
public interface BankGateway {

    /** Whether the bank has an account for this currency. */
    boolean available(PaymentMode mode, String currency);

    /** Opens a card session for the transaction; empty when the bank did not open one. */
    Optional<Session> open(Request request, String orderId, String returnUrl, String cancelUrl);

    /** Reads the payment from the bank. */
    Authorization verify(Request request);

    /** Takes exactly the requested amount of a verified authorization. */
    Settlement capture(Request request);

    /** Gives the authorized money back without taking it (void). */
    Settlement release(Request request);

    /** @param amount what the customer must be charged, always from the server */
    record Request(PaymentMode mode, String currency, String transactionId, BigDecimal amount) {
    }

    /**
     * @param successIndicator secret the bank sends back with the customer only after a completed payment; never sent to
     *                         the browser by us
     */
    record Session(String merchant, String sessionId, String successIndicator, String amount, String checkoutScriptUrl) {

        @Override
        public String toString() {
            return "Session[merchant=" + merchant + ", amount=" + amount + "]";
        }
    }

    enum Authorization {
        /** The bank holds exactly the requested amount and currency. */
        AUTHORIZED,
        /** The bank holds money, but not the requested amount or currency. */
        WRONG_AMOUNT,
        /** The bank holds nothing for this transaction. */
        NOT_AUTHORIZED,
        /** The bank did not answer; nothing is known. */
        UNREACHABLE
    }

    enum Result { DONE, REFUSED, UNKNOWN }

    /** One bank call to keep in {@code TT_TS_TRANSACTION_RESPONSES}. */
    record Call(String requestType, String response) {
    }

    record Settlement(Result result, String orderStatus, String authorizationCode, String receipt, List<Call> calls) {

        public Settlement {
            calls = calls == null ? List.of() : List.copyOf(calls);
        }
    }
}
