package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.RefundAmounts.Share;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import com.odeysys.common.bookingdetails.model.WalletBalances;
import com.odeysys.common.bookingdetails.model.WalletRefund;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRequestStatus;
import com.odeysys.common.bookingdetails.repository.RefundCreditRepository;
import com.odeysys.common.bookingdetails.repository.RefundCreditRepository.RefundRecord;
import com.odeysys.common.bookingdetails.repository.RefundRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Credits the agency wallet with a void or refund request: port of legacy {@code PnrQueryServiceImpl.autoRefund} and
 * {@code RefundServiceImpl.processRefundTransaction}. Not the booking payment's wallet service, which debits.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundCreditService {

    /** Cancelled, partially cancelled, voided, partially voided. */
    private static final Set<Integer> REFUNDABLE_STATUSES = Set.of(8, 9, 12, 30);
    private static final DateTimeFormatter MOD_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final RefundCreditRepository credits;
    private final RefundRequestRepository requests;
    private final BookingDetailsRepository bookings;
    private final RefundIds ids;

    /**
     * Records the refund, credits the wallet and marks the request refunded in one transaction. The request leaves
     * {@link RefundRequest#INITIATED} in that same commit, so a request is credited once at most. Legacy marked it
     * afterwards, and reported a refund it had skipped as done.
     *
     * @param transactionId the booking's payment transaction, may be null
     * @throws RuntimeException nothing was credited or recorded
     */
    @Transactional
    public void credit(int requestId, RefundRequest request, RefundBooking booking, String transactionId) {
        LocalDateTime time = LocalDateTime.now();
        Timestamp now = Timestamp.valueOf(time);
        if (!requests.moveStatus(requestId, RefundRequest.INITIATED, RefundRequest.REFUNDED, null, now)) {
            throw new IllegalStateException("Request " + request.refundId() + " was already processed");
        }
        int flightId = booking.book().id();
        int bookingStatus = credits.lockBooking(flightId).orElse(0);
        if (!REFUNDABLE_STATUSES.contains(bookingStatus)) {
            throw new IllegalStateException("Booking status " + bookingStatus + " is not refundable");
        }
        List<Integer> passengerNos = request.passengerNos();
        Map<Integer, Boolean> cancelled = credits.cancelledPassengers(flightId);
        if (!passengerNos.stream().allMatch(no -> cancelled.getOrDefault(no, false))) {
            throw new IllegalStateException("Passengers " + passengerNos + " are not all cancelled");
        }
        BigDecimal gross = request.amounts().gross();
        BigDecimal charge = request.amounts().charge();
        if (money(gross).compareTo(money(credits.saleAmount(flightId, passengerNos))) > 0) {
            throw new IllegalStateException("Refund " + gross + " is more than the passengers were sold for");
        }

        String refundId = record(request, transactionId, gross, charge, cancelled.keySet(), now);
        creditWallet(refundId, request, booking, transactionId, gross.subtract(charge).max(BigDecimal.ZERO), time);
        log.info("[RefundCreditService][credit] booking={} request={} credited {} {}", request.bookingRef(),
                request.refundId(), request.amounts().refund(), booking.book().currency());
    }

    /** @return the id of the booking's refund record: the first refund's */
    private String record(RefundRequest request, String transactionId, BigDecimal gross, BigDecimal charge,
                          Set<Integer> bookingPassengers, Timestamp now) {
        RefundRecord earlier = credits.lockRefund(request.bookingRef()).orElse(null);
        Set<Integer> refunded = earlier == null ? new HashSet<>() : credits.refundedPassengers(earlier.seqNo());
        if (request.passengerNos().stream().anyMatch(refunded::contains)) {
            throw new IllegalStateException("Passengers " + request.passengerNos() + " are already refunded");
        }
        refunded.addAll(request.passengerNos());
        refunded.addAll(rejectedPassengers(request.bookingRef()));
        int status = refunded.containsAll(bookingPassengers) ? RefundRequest.REFUNDED
                : RefundRequest.PARTIALLY_REFUNDED;

        String refundId;
        int seqNo;
        if (earlier == null) {
            refundId = request.refundId();
            seqNo = credits.insertRefund(refundId, request.bookingRef(), status, gross, charge, transactionId,
                    request.partial(), request.userId(), now);
        } else {
            refundId = earlier.refundId();
            seqNo = earlier.seqNo();
            credits.updateRefund(seqNo, status, earlier.refundAmount().add(gross),
                    earlier.cancellationAmount().add(charge), request.partial(), request.userId(), now);
        }
        String creditNoteNo = ids.creditNote();
        boolean first = true;
        for (Share share : request.amounts().shares()) {
            credits.insertRefundedPassenger(seqNo, refundId, share, first ? gross : BigDecimal.ZERO,
                    first ? charge : BigDecimal.ZERO, creditNoteNo, request.userId(), now);
            first = false;
        }
        return refundId;
    }

    /** Passengers whose latest request was rejected: nothing more is expected for them. */
    private Set<Integer> rejectedPassengers(String bookingRef) {
        Set<Integer> seen = new HashSet<>();
        Set<Integer> rejected = new HashSet<>();
        for (PassengerRequestStatus row : bookings.refundRequestPassengerStatuses(bookingRef)) {
            if (seen.add(row.passengerNo()) && Integer.valueOf(RefundRequest.REJECTED).equals(row.status())) {
                rejected.add(row.passengerNo());
            }
        }
        return rejected;
    }

    private void creditWallet(String refundId, RefundRequest request, RefundBooking booking, String transactionId,
                              BigDecimal amount, LocalDateTime time) {
        Timestamp now = Timestamp.valueOf(time);
        String organization = booking.book().agencyId();
        String currency = booking.book().currency();
        String reference = ids.refund();
        int userId = request.userId();
        WalletBalances before = credits.lockWallet(organization)
                .orElseThrow(() -> new IllegalStateException("No wallet for " + organization));
        WalletRefund change = WalletRefund.of(before, amount);
        int sequence = credits.lockLastAuditSequence(organization);

        credits.insertRefundHistory(refundId, reference, request.amounts().gross(), userId, now);
        credits.insertWalletAudit(organization, sequence + 1, 0, amount, currency, before, transactionId, userId, now);
        if (credits.creditWallet(organization, change, userId, reference, MOD_TIME.format(time)) != 1) {
            throw new IllegalStateException("Wallet of " + organization + " was not updated");
        }
        credits.insertSettlement(organization, reference, amount, change, now);
        credits.insertWalletAudit(organization, sequence + 2, 1, amount, currency, before.plus(change), transactionId,
                userId, now);
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
