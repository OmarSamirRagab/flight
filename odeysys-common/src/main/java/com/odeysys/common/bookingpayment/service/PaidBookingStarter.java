package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.service.HoldBookingWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;

/**
 * Saves a new order with its booking and its payment in one transaction, before any money or supplier is involved: a
 * failure leaves nothing behind (legacy wrote them one after the other).
 */
@Service
@RequiredArgsConstructor
public class PaidBookingStarter {

    private final HoldBookingWriter bookings;
    private final BookingTransactionService transactions;

    /** @throws com.odeysys.common.error.legacy.LegacyErrorModelException 400 the passengers are already booked */
    @Transactional
    public StartedPayment create(HoldBookingRows rows, BookingAgent agent, LocalDate firstTravelDate, Timestamp now,
                                 int credentialId, Payer payer, PaymentMode mode, PaymentAmounts amounts) {
        HoldBookingWriter.SavedHold saved = bookings.saveNew(rows, agent, firstTravelDate, now);
        return transactions.start(payer, BookingTarget.created(saved, credentialId), mode, amounts);
    }
}
