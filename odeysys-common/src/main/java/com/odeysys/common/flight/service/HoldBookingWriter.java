package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.HoldOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.HoldBookingRepository;
import com.odeysys.common.flight.repository.HoldBookingRepository.Table;
import com.odeysys.common.flight.repository.TripHashRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The database writes of a hold booking, each step in one transaction: {@link #saveNew} everything before the supplier
 * call (legacy wrote it in five separate transactions, so a failure could leave an order without a booking or a trip
 * hash without either), {@link #applyOutcome} everything after it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HoldBookingWriter {

    /** Legacy {@code BookingValidationStatus.DUPLICATE_BOOKING}. */
    public static final String MSG_DUPLICATE_BOOKING =
            "One or more passengers already have a booking with the same details. Please contact Admin for booking.";
    private static final DateTimeFormatter GMT = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss 'GMT'", Locale.ENGLISH);

    private final HoldBookingRepository repository;
    private final TripHashRepository tripHashes;
    private final BookingTravellerRepository travellers;
    private final JsonMapper jsonMapper;

    /** Keys of the saved rows. */
    public record SavedHold(long orderPk, long flightBookId, String orderId, String bookingRef,
                            BigDecimal orderTotal, LocalDate firstTravelDate, int userId) {
    }

    /**
     * Duplicate check, traveller profiles, trip hashes, the order (customer, product reference) and the booking with
     * all its children, in one transaction: any failure leaves nothing behind.
     *
     * @throws LegacyErrorModelException 400 duplicate booking (an existing booking, or a trip hash already taken)
     */
    @Transactional
    public SavedHold saveNew(HoldBookingRows rows, BookingAgent agent, LocalDate firstTravelDate, Timestamp now) {
        refuseDuplicates(rows);
        return insert(rows, agent, firstTravelDate, now);
    }

    /**
     * An automated reissue's new booking: legacy skipped the duplicate check, which finds the booking being reissued,
     * and the trip hashes are taken by the reissue once the exchange is confirmed. Same transaction rules as
     * {@link #saveNew}.
     */
    @Transactional
    public SavedHold saveReissue(HoldBookingRows rows, BookingAgent agent, LocalDate firstTravelDate, Timestamp now) {
        if (!rows.tripHashes().isEmpty()) {
            throw new IllegalArgumentException("a reissue booking takes its trip hashes after the exchange");
        }
        return insert(rows, agent, firstTravelDate, now);
    }

    private SavedHold insert(HoldBookingRows rows, BookingAgent agent, LocalDate firstTravelDate, Timestamp now) {
        List<Integer> travellerIds = saveTravellers(rows.passengerTravellers(), agent, now);
        for (int i = 0; i < rows.passengers().size(); i++) {
            rows.passengers().get(i).put("TRAVELER_ID", travellerIds.get(i));
        }
        rows.customer().put("TRAVELER_ID", String.valueOf(travellerIds.getFirst()));
        rows.customer().put("CUSTOMER_REF_ID", String.valueOf(travellerIds.getFirst()));

        try {
            for (int i = 0; i < rows.tripHashes().size(); i++) {
                tripHashes.insert(rows.bookingRef(), i + 1, rows.tripHashes().get(i));
            }
        } catch (DuplicateKeyException e) {
            log.warn("[HoldBookingWriter][saveNew] trip hash taken for {}: {}", rows.bookingRef(), e.getMessage());
            throw new LegacyErrorModelException(400, MSG_DUPLICATE_BOOKING);
        }

        long orderPk = repository.insertReturningId(Table.TT_TS_AGENT_ORDER, rows.order());
        repository.insertChild(Table.TT_TS_AGENT_ORDER_PRODUCT_REF, orderPk, rows.productRef());
        repository.insertChild(Table.TT_TS_AGENT_ORDER_CUSTOMER, orderPk, rows.customer());

        long bookId = repository.insertReturningId(Table.TT_TS_FLIGHT_BOOK, rows.book());
        rows.segments().forEach(r -> repository.insertChild(Table.TT_TS_FB_SEGMENT_DETAIL, bookId, r));
        rows.passengers().forEach(r -> repository.insertChild(Table.TT_TS_FB_PASSENGER_DETAIL, bookId, r));
        rows.paxSegments().forEach(r -> repository.insertChild(Table.TT_TS_FB_PAX_SEG_BOOK_DETAIL, bookId, r));
        rows.legs().forEach(r -> repository.insertChild(Table.TT_TS_FB_FLIGHTS_LEG_DETAIL, bookId, r));
        repository.insertChild(Table.TT_TS_FB_INVOICE_DETAIL, bookId, rows.invoice());
        if (!rows.taxBreakup().isEmpty()) {
            repository.insertTaxBreakup(bookId, rows.bookingRef(), jsonMapper.writeValueAsString(rows.taxBreakup()));
        }
        rows.extras().forEach(extra -> repository.insertExtra(bookId, extra));
        repository.insertNdcResponse(bookId, rows.bookingRef());
        // Legacy left the extras out of the order total here, after it had saved the order with them.
        BigDecimal orderTotal = ((BigDecimal) rows.book().get("TOTAL_ODEYSYS_FARE")).add(rows.extrasTotal());
        log.info("[HoldBookingWriter][saveNew] order={} booking={} passengers={}", rows.orderId(), rows.bookingRef(),
                rows.passengers().size());
        return new SavedHold(orderPk, bookId, rows.orderId(), rows.bookingRef(), orderTotal, firstTravelDate,
                agent.userId());
    }

    /** Legacy {@code isBookingWithSameDetailsExists}: a passenger already booked on one of the journeys. */
    private void refuseDuplicates(HoldBookingRows rows) {
        List<TripHashRepository.Journey> journeys = rows.journeys().stream()
                .map(j -> new TripHashRepository.Journey(j.origin(), j.destination())).toList();
        for (HoldBookingRows.PassengerKey p : rows.passengerKeys()) {
            for (String bookingRef : tripHashes.findBookingsByPassenger(p.firstName(), p.lastName(),
                    p.documentNumber(), journeys)) {
                for (HoldBookingRows.JourneyKey j : rows.journeys()) {
                    if (tripHashes.legExists(j.date(), j.time(), bookingRef)) {
                        log.warn("[HoldBookingWriter][refuseDuplicates] {} {} already in {}", p.firstName(),
                                p.lastName(), bookingRef);
                        throw new LegacyErrorModelException(400, MSG_DUPLICATE_BOOKING);
                    }
                }
            }
        }
    }

    /** Legacy {@code checkSaveTravellerDetail}: found by e-mail and first name in the agency/branch, else created. */
    private List<Integer> saveTravellers(List<HoldBookingRows.Traveller> list, BookingAgent agent, Timestamp now) {
        return list.stream().map(t -> {
            String nationality = travellers.findCountryId(t.nationalityCode()).map(String::valueOf).orElse(null);
            BookingTravellerRepository.Fields fields = new BookingTravellerRepository.Fields(t.title(), t.firstName(),
                    t.lastName(), t.gender(), t.dob() == null ? null : Date.valueOf(t.dob()), t.email(),
                    t.phoneCode(), t.phone(), nationality, t.documentType(), t.documentId(),
                    t.documentExpiry() == null ? null : Timestamp.valueOf(t.documentExpiry().atStartOfDay()));
            String by = String.valueOf(agent.userId());
            return travellers.findId(t.email(), t.firstName(), agent.agencyCode(), agent.branchCode())
                    .map(id -> {
                        travellers.update(id, fields, by, now);
                        return id;
                    })
                    .orElseGet(() -> {
                        int id = travellers.nextPaxId();
                        travellers.insert(id, fields, agent.agencyCode(), agent.branchCode(), by, now);
                        return id;
                    });
        }).toList();
    }

    /**
     * Legacy {@code updateBookingRecord} + {@code processDBDetailsFlight} + {@code processAgentOrderLogNotes} +
     * {@code FlightBookingManager.updateAgentModalStatus}, and the trip-hash release of a failed booking
     * ({@code clearTripHashIfApplicable}), in one transaction.
     */
    @Transactional
    public void applyOutcome(SavedHold saved, HoldOutcome outcome, int credentialId, String instanceId,
                             LocalDateTime nowTime) {
        Timestamp now = Timestamp.valueOf(nowTime);
        int status = outcome.bookingStatus();
        String responseOrderId = outcome.onHold() && outcome.bookingToken() != null
                && !outcome.bookingToken().isBlank() && outcome.bookingToken().length() <= 500
                ? outcome.bookingToken() : null;
        int updated = repository.updateBook(saved.flightBookId(), new HoldBookingRepository.BookUpdate(status,
                outcome.onHold() ? 0 : 2, outcome.lastTicketingDate() == null ? null
                : Timestamp.valueOf(outcome.lastTicketingDate().atStartOfDay()), instanceId, responseOrderId, now));
        if (updated != 1) {
            throw new IllegalStateException("Booking " + saved.bookingRef() + " is no longer at status 0");
        }
        if (outcome.onHold()) {
            repository.updateNdcResponse(saved.flightBookId(), outcome.bookingToken());
        }
        repository.updateSegments(saved.flightBookId(), status, outcome.pnr(), outcome.gdsPnr(), now);
        repository.updatePaxSegments(saved.flightBookId(), status);
        if (outcome.answered()) {
            repository.updateInvoiceAnswered(saved.flightBookId(), credentialId);
        }
        String errorMessage = truncate(outcome.errorMessage(), 500);
        if (!outcome.onHold()) {
            repository.insertError(saved.flightBookId(), saved.bookingRef(),
                    truncate(outcome.errorCode() == null ? "ERR" : outcome.errorCode(), 50), errorMessage, now);
        }

        String note;
        if (outcome.onHold()) {
            note = "Booking has been on hold with PNR Number: " + outcome.gdsPnr();
        } else if (errorMessage != null) {
            note = "Booking has been Failed due to " + errorMessage;
        } else {
            note = "Booking has been failed.";
        }
        repository.insertLogNote(saved.orderPk(), repository.findLastLogSeq(saved.orderPk()) + 1, status, note,
                GMT.format(nowTime.atZone(java.time.ZoneId.systemDefault()).withZoneSameInstant(ZoneOffset.UTC)), now);

        repository.updateOrderStatus(saved.orderPk(), status,
                Timestamp.valueOf(paymentDueDate(saved.firstTravelDate(), nowTime).atStartOfDay()),
                saved.orderTotal());
        String transactionId = repository.findInvoiceTransactionId(saved.flightBookId()).orElse(null);
        repository.updateProductRef(saved.orderPk(), saved.bookingRef(), status, transactionId, saved.userId(), now);
        repository.insertQueueHistory(saved.orderPk(), saved.bookingRef(), status, saved.userId(), now);
        if (!outcome.onHold()) {
            tripHashes.release(saved.bookingRef());
        }
    }

    /**
     * Last resort when {@link #applyOutcome} failed: the status, an error row and the trip-hash release in their own
     * transaction, so the booking never stays at status 0 silently.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markStatusOnly(SavedHold saved, int status, String code, String message, LocalDateTime nowTime) {
        Timestamp now = Timestamp.valueOf(nowTime);
        repository.updateBookStatusOnly(saved.flightBookId(), status, now);
        repository.insertError(saved.flightBookId(), saved.bookingRef(), truncate(code, 50), truncate(message, 500),
                now);
        if (status != HoldOutcome.ON_HOLD) {
            tripHashes.release(saved.bookingRef());
        }
    }

    /**
     * Legacy {@code FlightBookingHelper.getPaymentDueDate}: whole days from now to the first travel date (midnight),
     * under 3 today, 3-7 tomorrow, 8-10 in two days, else in three days.
     */
    static LocalDate paymentDueDate(LocalDate travelDate, LocalDateTime now) {
        long days = Duration.between(now, travelDate.atStartOfDay()).toMillis() / (1000L * 60 * 60 * 24);
        LocalDate today = now.toLocalDate();
        if (days < 3) {
            return today;
        }
        if (days <= 7) {
            return today.plusDays(1);
        }
        if (days <= 10) {
            return today.plusDays(2);
        }
        return today.plusDays(3);
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
