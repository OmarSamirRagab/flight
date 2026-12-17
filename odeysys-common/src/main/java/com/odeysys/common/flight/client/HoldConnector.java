package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;

import java.util.List;

/** Holds a confirmed offer at the supplier (legacy book-and-hold: a PNR without ticketing). */
public interface HoldConnector {

    boolean supports(SupplierAccount account);

    /** False: the booking with these extras must be refused, never made without them. */
    default boolean supportsExtras(SupplierAccount account, SelectedExtras extras) {
        return extras.none();
    }

    HoldResult hold(SupplierAccount account, HoldCall call);

    /**
     * @param fareConfirmResponseId the supplier response id to continue from (the latest passenger step's, else the
     *                              fare-confirm one)
     * @param selectedOfferId       the offer id to hold (the latest passenger step's, else the confirmed one)
     * @param passengers            as entered; {@code contactEmail} replaces their e-mails when not null
     */
    record HoldCall(SupplierOfferState offer, String fareConfirmResponseId, String selectedOfferId,
                    List<PassengerInput> passengers, String contactEmail, boolean sendEmailNotification,
                    String correlationId, SelectedExtras extras) {

        public HoldCall {
            extras = extras == null ? SelectedExtras.NONE : extras;
        }
    }

    enum Kind {
        /** The supplier answered (with or without a PNR). */
        ANSWERED,
        /** The supplier refused the hold with a reason. */
        REJECTED,
        /** No hold was made (no endpoint, connection refused, an error without a body). */
        FAILED,
        /** Unknown whether the airline holds a PNR (timeout, unreadable or empty answer). */
        UNCERTAIN
    }

    record HoldResult(Kind kind, String pnr, String gdsPnr, String bookingToken, String errorCode, String message) {

        public static HoldResult answered(String pnr, String gdsPnr, String bookingToken) {
            return new HoldResult(Kind.ANSWERED, pnr, gdsPnr, bookingToken, null, null);
        }

        public static HoldResult of(Kind kind, String errorCode, String message) {
            return new HoldResult(kind, null, null, null, errorCode, message);
        }
    }
}
