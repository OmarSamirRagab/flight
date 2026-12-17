package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.model.TransactionStatus;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository;
import com.odeysys.common.flight.service.BookingIds;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;

/** The transaction rows of a booking payment, written before anything is charged (legacy {@code savePaymentDetail}). */
@Service
@RequiredArgsConstructor
public class BookingTransactionService {

    private static final String TRANSACTION_INFIX = "-TR";
    /** {@code FOP_CUSTOMER}: 2 wallet; legacy left 0 for a hosted bank page (no card number). */
    private static final int FOP_WALLET = 2;

    private final BookingTransactionRepository repository;

    @Transactional
    public StartedPayment start(Payer payer, BookingTarget booking, PaymentMode mode, PaymentAmounts amounts) {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        String transactionId = payer.refPrefix() + TRANSACTION_INFIX + BookingIds.randomSuffix(LocalDate.now());
        int customerFop = mode == PaymentMode.WALLET ? FOP_WALLET : 0;
        long pk = repository.insert(new BookingTransactionRepository.NewTransaction(booking.orderId(), transactionId,
                mode.id(), mode.gatewayId(), payer.userId(), amounts.payAmount(), amounts.gatewayAmount(),
                amounts.surcharge(), amounts.surchargePercent(), amounts.total(), amounts.adjustment(),
                payer.currency(), TransactionStatus.INITIATED, mode.isBank() ? TransactionStatus.BANK_INITIAL : null,
                payer.sessionId(), customerFop, repository.findBatchNumber(), now));
        repository.insertDetails(pk, booking.bookingRef(), customerFop, payer.userId(), now);
        return new StartedPayment(pk, transactionId, mode, amounts, booking);
    }
}
