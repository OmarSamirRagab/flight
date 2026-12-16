package com.odeysys.common.bookingdetails.client;

import java.math.BigDecimal;
import java.util.List;

/** What a supplier answered to a void or a refund. */
public sealed interface SupplierAnswer {

    /** Nothing was cancelled; {@code message} is for the agent and may be null. */
    record Refused(String message) implements SupplierAnswer {}

    /**
     * The supplier may have cancelled the tickets: no answer, an unreadable one, or one that does not say. Never sent
     * again automatically.
     */
    record Unknown(String reason) implements SupplierAnswer {}

    /** The supplier voided these tickets, maybe not all the requested ones. */
    record Voided(List<String> ticketNumbers) implements SupplierAnswer {}

    /**
     * The supplier cancelled and refunded, in its own currency.
     *
     * @param complete false when it sent no amounts: an admin must check them
     */
    record Refunded(BigDecimal amount, BigDecimal penalty, boolean complete) implements SupplierAnswer {}
}
