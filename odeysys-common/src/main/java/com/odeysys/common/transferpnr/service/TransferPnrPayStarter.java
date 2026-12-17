package com.odeysys.common.transferpnr.service;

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
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository.NewOwner;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository.TransferRequest;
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
 * Everything the transfer writes before money moves, in one transaction (legacy order: request accepted, booking
 * handed over, payment rows): nothing is charged when it fails, and nothing of it stays half done.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransferPnrPayStarter {

    private final TransferPnrRepository repository;
    private final HeldBookingRepository heldBookings;
    private final BookingTransactionService transactions;

    /**
     * @param request the pending request, read before; it is claimed here, so it is paid once
     * @param owner   the target agency, which pays
     */
    @Transactional
    public StartedPayment start(TransferRequest request, NewOwner owner, Payer payer, Book book, FlightOffer offer,
                                BigDecimal agentMarkup, PaymentMode mode, PaymentAmounts amounts, BigDecimal extras) {
        String agency = heldBookings.lockOrderAgency(book.id()).orElse(null);
        if (agency == null || !agency.equalsIgnoreCase(request.fromAgency())) {
            throw failed(book);
        }
        if (repository.closePending(request.id(), TransferPnrRepository.ACCEPTED, owner.userId()) != 1) {
            throw failed(book);
        }
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        if (repository.moveOwnership(book.id(), book.orderPk(), owner, now) != 1) {
            throw failed(book);
        }
        FlightOffer.Pricing p = offer.pricing();
        BigDecimal odeysysFare = p.sellingPrice().subtract(p.discount());
        HeldBookingRepository.Fares fares = new HeldBookingRepository.Fares(odeysysFare, p.markup(), p.discount(),
                p.serviceCharge(), p.agencyMarkup(), agentMarkup, odeysysFare.add(extras),
                odeysysFare.add(extras).add(p.agencyMarkup()).add(agentMarkup), extras);
        if (heldBookings.updateFares(book.id(), fares, owner.userId(), now) != 1) {
            throw failed(book);
        }
        LocalDate travel = heldBookings.findSegments(book.id()).stream()
                .map(HeldBookingRepository.Segment::travelDate).filter(Objects::nonNull).findFirst()
                .map(LocalDateTime::toLocalDate).orElse(LocalDate.now());
        BookingTarget target = new BookingTarget(book.orderPk(), book.id(), book.orderId(), book.bookingRef(),
                odeysysFare.add(extras), travel, owner.userId(), BookingTarget.ON_HOLD,
                PayAfterHoldService.credentialId(book));
        log.info("[TransferPnrPayStarter][start] booking={} accepted by {} from {}, fare {}", book.bookingRef(),
                owner.agencyCode(), request.fromAgency(), odeysysFare);
        return transactions.start(payer, target, mode, amounts);
    }

    /** Legacy {@code BookingException(THE_USER_IS_NOT_AUTHORIZED_TO_TAKE_ACTION_ON_THIS_PNR)}. */
    private static BookingFailedException failed(Book book) {
        return new BookingFailedException(TransferPnrService.MSG_NOT_YOURS, book.orderId(), book.bookingRef());
    }
}
