package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;

/**
 * Books and tickets a confirmed offer at the supplier in one call (legacy "book", without hold). The call issues tickets
 * the agency pays for: it is never repeated, and an answer that does not settle the result is
 * {@link TicketOutcome.Status#UNKNOWN}.
 */
public interface BookConnector {

    boolean supports(SupplierAccount account);

    TicketOutcome book(SupplierAccount account, HoldConnector.HoldCall call);
}
