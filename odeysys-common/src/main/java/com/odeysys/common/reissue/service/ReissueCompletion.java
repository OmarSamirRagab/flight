package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingpayment.repository.PaidBookingRepository;
import com.odeysys.common.flight.repository.HoldBookingRepository;
import com.odeysys.common.flight.repository.TripHashRepository;
import com.odeysys.common.reissue.repository.ReissueBookRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * What a confirmed exchange writes about the booking it replaced, only after the airline confirmed it (legacy wrote the
 * history row and retired the booking when it saved the new one, before the exchange): the history row, the old
 * booking retired (7, its order line and order 29), the approved offer as record data, and the passengers' trip
 * hashes moved to the new booking. Each step is on its own; one that fails never undoes the exchange or hides it:
 * it is logged and noted on the new order, which goes to the staff queue.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReissueCompletion {

    /** Legacy queue "payment failure", the note type the booking payment problems use. */
    private static final int NOTE_TYPE = 27;
    private static final DateTimeFormatter GMT = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss 'GMT'", Locale.ENGLISH);

    private final ReissueBookRepository repository;
    private final TripHashRepository tripHashes;
    private final HoldBookingRepository bookings;
    private final PaidBookingRepository paidBookings;

    /** Never throws: the exchange is done. */
    public void complete(ReissueTicketing.Order order) {
        String old = order.oldBookingRef();
        String created = order.newBookingRef();
        if (!step(order, "reissue history", () -> repository.insertHistory(old, created))) {
            // Without the history row the booking could be reissued again: retiring it still blocks that.
            log.error("[ReissueCompletion][complete] booking={} new={} has no history row", old, created);
        }
        step(order, "old booking retirement", () -> {
            if (repository.markReissued(old, order.userId()) == 0) {
                throw new IllegalStateException("booking " + old + " was no longer at status 2");
            }
        });
        step(order, "offer record", () -> {
            if (repository.updateRecordData(old, created, order.recordData(), order.negative()) == 0) {
                throw new IllegalStateException("no history row to attach the offer to");
            }
        });
        step(order, "trip hashes", () -> {
            tripHashes.release(old);
            for (int i = 0; i < order.tripHashes().size(); i++) {
                tripHashes.insert(created, i + 1, order.tripHashes().get(i));
            }
        });
        log.info("[ReissueCompletion][complete] booking={} reissued into {}", old, created);
    }

    private boolean step(ReissueTicketing.Order order, String what, Runnable step) {
        try {
            step.run();
            return true;
        } catch (RuntimeException e) {
            log.error("[ReissueCompletion][step] booking={} new={} EXCHANGED BUT {} NOT RECORDED", order.oldBookingRef(),
                    order.newBookingRef(), what, e);
            note(order, "Reissue of " + order.oldBookingRef() + " was exchanged at the airline but the " + what
                    + " was not recorded; complete it by hand.");
            return false;
        }
    }

    private void note(ReissueTicketing.Order order, String text) {
        try {
            LocalDateTime now = LocalDateTime.now();
            bookings.insertLogNote(order.newOrderPk(), bookings.findLastLogSeq(order.newOrderPk()) + 1, NOTE_TYPE,
                    text.length() > 500 ? text.substring(0, 500) : text,
                    GMT.format(now.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneOffset.UTC)),
                    Timestamp.valueOf(now));
            paidBookings.placeInQueue(order.newOrderPk());
        } catch (RuntimeException e) {
            log.error("[ReissueCompletion][note] order {} note not written: {}", order.newOrderPk(), text, e);
        }
    }
}
