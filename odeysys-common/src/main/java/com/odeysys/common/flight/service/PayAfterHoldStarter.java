package com.odeysys.common.flight.service;

import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingTransactionService;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.repository.HeldBookingRepository.Book;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * The new prices of a held booking (when they changed since the hold, legacy {@code updateBookingFareRecords}) and its
 * payment rows, in one transaction and only while the booking is still on hold.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayAfterHoldStarter {

    private final HeldBookingRepository repository;
    private final BookingTransactionService transactions;

    @Transactional
    public StartedPayment start(Payer payer, Book book, FlightOffer offer, BigDecimal agentMarkup, PaymentMode mode,
                                PaymentAmounts amounts, BigDecimal extras) {
        FlightOffer.Pricing p = offer.pricing();
        BigDecimal odeysysFare = p.sellingPrice().subtract(p.discount());
        if (odeysysFare.compareTo(book.odeysysFare()) != 0 || p.agencyMarkup().compareTo(book.agencyMarkup()) != 0) {
            HeldBookingRepository.Fares fares = new HeldBookingRepository.Fares(odeysysFare, p.markup(),
                    p.discount(), p.serviceCharge(), p.agencyMarkup(), agentMarkup, odeysysFare.add(extras),
                    odeysysFare.add(extras).add(p.agencyMarkup()).add(agentMarkup), extras);
            if (repository.updateFares(book.id(), fares, payer.userId(), Timestamp.valueOf(LocalDateTime.now())) != 1) {
                throw new BookingFailedException(PayAfterHoldService.MSG_ALREADY_PAID, book.orderId(),
                        book.bookingRef());
            }
            log.info("[PayAfterHoldStarter][start] booking={} price {} -> {}", book.bookingRef(), book.odeysysFare(),
                    odeysysFare);
        }
        LocalDate travel = repository.findSegments(book.id()).stream().map(HeldBookingRepository.Segment::travelDate)
                .filter(Objects::nonNull).findFirst().map(LocalDateTime::toLocalDate).orElse(LocalDate.now());
        BookingTarget target = new BookingTarget(book.orderPk(), book.id(), book.orderId(), book.bookingRef(),
                odeysysFare.add(extras), travel, book.createdBy(), BookingTarget.ON_HOLD, HeldOfferBuilder.credentialId(book));
        return transactions.start(payer, target, mode, amounts);
    }
}
