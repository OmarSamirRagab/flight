package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;

import java.util.List;

/**
 * Tickets a held booking at the supplier (legacy pay later booking). Never repeated; an answer that does not settle the
 * result is {@link TicketOutcome.Status#UNKNOWN}.
 */
public interface PayAfterHoldConnector {

    boolean supports(SupplierAccount account);

    TicketOutcome pay(SupplierAccount account, Call call);

    /**
     * @param pnr          airline PNR of the hold
     * @param gdsPnr       service provider PNR of the hold
     * @param bookingToken the supplier's booking token of the hold (legacy {@code responseOrderId})
     * @param passengers   the booked passengers by {@code PASSENGER_NO}, to place the tickets
     */
    record Call(String pnr, String gdsPnr, String bookingToken, String leadLastName, boolean sendEmailNotification,
                List<Passenger> passengers, String correlationId) {
    }

    record Passenger(int no, String firstName, String lastName) {
    }
}
