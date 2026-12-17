package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingTransactionService;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.service.HoldBookingWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;

/** The reissue's new order and booking and its payment rows, in one transaction, before money or supplier. */
@Service
@RequiredArgsConstructor
public class ReissuePayStarter {

    private final HoldBookingWriter bookings;
    private final BookingTransactionService transactions;

    @Transactional
    public StartedPayment create(HoldBookingRows rows, BookingAgent agent, LocalDate firstTravelDate, Timestamp now,
                                 int credentialId, Payer payer, PaymentMode mode, PaymentAmounts amounts) {
        HoldBookingWriter.SavedHold saved = bookings.saveReissue(rows, agent, firstTravelDate, now);
        return transactions.start(payer, BookingTarget.created(saved, credentialId), mode, amounts);
    }
}
