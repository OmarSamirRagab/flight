package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;

import java.util.List;

/** Registers the passengers of a confirmed offer with the supplier before ancillaries and booking (legacy add-pax). */
public interface PassengerConnector {

    boolean supportsAddPax(SupplierAccount account);

    /**
     * @param offer           supplier state of the confirmed offer (service supplier and market)
     * @param responseId      the supplier response id to continue from
     * @param selectedOfferId the confirmed offer id
     */
    AddPaxResult addPassengers(SupplierAccount account, SupplierOfferState offer, String responseId,
                               String selectedOfferId, List<PassengerInput> passengers, String correlationId);

    /**
     * @param rejection the supplier's reason when it refused the passengers (shown to the agent), else null
     * @param failure   why there is no usable answer (timeout, unreadable answer; for the log), else null
     */
    record AddPaxResult(String offerId, String responseId, String rejection, String failure) {

        public static AddPaxResult rejected(String reason) {
            return new AddPaxResult(null, null, reason, null);
        }

        public static AddPaxResult failed(String reason) {
            return new AddPaxResult(null, null, null, reason);
        }
    }
}
