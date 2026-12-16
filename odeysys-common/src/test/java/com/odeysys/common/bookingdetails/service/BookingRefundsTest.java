package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.ItineraryItem.AutoReissueHistory;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Passenger;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Refund;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.CancellationRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.CancellationRuleRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRequestStatus;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundDetailsRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundRequestPassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundRequestRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.ReissueHistoryRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BookingRefundsTest {

    private static final Map<Integer, String> NAMES = Map.of(1, "Ahmed Hassan", 2, "Mona Ali", 3, "Baby");

    @Test
    void requestsAndRecordedRefundsAreListedOldestFirst() {
        RefundRequestRow request = new RefundRequestRow(10, "RF-REQ", true, bd("300"), bd("30"), bd("270"), 6,
                at(5), "ignored");
        List<RefundRequestPassengerRow> requestPassengers = List.of(
                new RefundRequestPassengerRow(10, 1, bd("10"), bd("100")),
                new RefundRequestPassengerRow(10, 1, bd("5"), bd("50")));
        RefundDetailsRow recorded = new RefundDetailsRow("RF-OLD", List.of(
                cancellation(1, 2, "CN1", at(2)),   // shown through the request: left out
                cancellation(2, 2, "CN1", at(3)),
                cancellation(3, 2, null, at(1))));

        List<Refund> refunds = BookingRefunds.refunds(recorded, List.of(request), Map.of(10, requestPassengers), NAMES);

        assertThat(refunds).extracting(Refund::refundId).containsExactly("RF-OLD", "RF-OLD", "RF-REQ");
        Refund noCreditNote = refunds.get(0);
        assertThat(noCreditNote.passengers()).singleElement().satisfies(p -> {
            assertThat(p.name()).isEqualTo("Baby");
            assertThat(p.initials()).isEqualTo("B");
        });
        Refund creditNote = refunds.get(1);
        assertThat(creditNote.passengers()).extracting(p -> p.passengerNo()).containsExactly(2);
        assertThat(creditNote.cancellationCharge()).isEqualTo(7.5);
        Refund online = refunds.get(2);
        assertThat(online.status()).isEqualTo(6);
        assertThat(online.remarks()).isNull();
        assertThat(online.cancelledAmount()).isEqualTo(300.0);
        assertThat(online.passengers()).singleElement().satisfies(p -> {
            assertThat(p.initials()).isEqualTo("AH");
            assertThat(p.refundAmount()).isEqualTo(150.0);
            assertThat(p.cancellationCharge()).isEqualTo(15.0);
        });
    }

    @Test
    void rejectedRequestKeepsOnlyPassengersNotRefundedManually() {
        RefundRequestRow rejected = new RefundRequestRow(11, "RF-REJ", false, null, null, null, 7, at(4),
                "no fare rules");
        RefundDetailsRow recorded = new RefundDetailsRow("RF-MAN", List.of(cancellation(1, 2, "CN9", at(6))));

        List<Refund> onlyManual = BookingRefunds.refunds(recorded, List.of(rejected),
                Map.of(11, List.of(new RefundRequestPassengerRow(11, 1, null, null))), NAMES);
        assertThat(onlyManual).extracting(Refund::refundId).containsExactly("RF-MAN");

        List<Refund> both = BookingRefunds.refunds(recorded, List.of(rejected),
                Map.of(11, List.of(new RefundRequestPassengerRow(11, 1, null, null),
                        new RefundRequestPassengerRow(11, 2, null, null))), NAMES);
        assertThat(both).extracting(Refund::refundId).containsExactly("RF-REJ", "RF-MAN");
        assertThat(both.getFirst().remarks()).isEqualTo("no fare rules");
        assertThat(both.getFirst().passengers()).extracting(p -> p.passengerNo()).containsExactly(2);
        assertThat(both.getFirst().passengers().getFirst().refundAmount()).isNull(); // not a partial refund
    }

    @Test
    void recordedRefundSetsStatusAndChargeAndCancelledTicketsDefaultToInitiated() {
        List<Passenger> passengers = List.of(passenger(1, 0, 2), passenger(2, 0, 8), passenger(3, 0, 8));
        List<CancellationRow> cancellations = List.of(cancellation(1, 2, "CN1", at(1)),
                new CancellationRow("RF", 5, null, null, null, at(1), null, 3));

        List<Passenger> result = BookingRefunds.withRecordedRefund(passengers, cancellations);

        assertThat(result).extracting(Passenger::refundStatus).containsExactly(2, 1, 5);
        assertThat(result).extracting(Passenger::cancellationCharge).containsExactly(5.0, null, null);
    }

    @Test
    void ruleLeviedPerBookingIsSplitInThree() {
        List<Passenger> passengers = List.of(passenger(1, 0, 2), passenger(2, 1, 8), passenger(3, 2, 2));

        List<Passenger> result = BookingRefunds.withCancellationRule(passengers,
                new CancellationRuleRow(1, 100.0, null, null));

        assertThat(result).extracting(Passenger::cancellationCharge).containsExactly(33.333, 33.333, 33.334);
        assertThat(result).extracting(Passenger::refundStatus).containsExactly(null, 1, null);
    }

    @Test
    void rulePerPassengerTypeAndNoRuleIsZero() {
        List<Passenger> passengers = List.of(passenger(1, 0, 2), passenger(2, 1, 2), passenger(3, 2, 2));

        assertThat(BookingRefunds.withCancellationRule(passengers, new CancellationRuleRow(0, 50.0, 25.0, null)))
                .extracting(Passenger::cancellationCharge).containsExactly(50.0, 25.0, 0.0);
        assertThat(BookingRefunds.withCancellationRule(passengers, null))
                .extracting(Passenger::cancellationCharge).containsExactly(0.0, 0.0, 0.0);
    }

    @Test
    void newestRequestStatusIsShownUnlessRefunded() {
        List<Passenger> passengers = List.of(passenger(1, 0, 8).withRefund(1, 0d),
                passenger(2, 0, 8).withRefund(2, 0d), passenger(3, 0, 2));
        List<PassengerRequestStatus> rows = List.of(new PassengerRequestStatus(1, 6),
                new PassengerRequestStatus(1, 7), new PassengerRequestStatus(2, 6),
                new PassengerRequestStatus(3, 1));

        assertThat(BookingRefunds.withRequestStatus(passengers, rows)).extracting(Passenger::refundStatus)
                .containsExactly(6, 2, null);
    }

    @Test
    void reissueHistoryNeedsMoreThanTheBookingItself() {
        ReissueHistoryRow original = new ReissueHistoryRow(at(1), "DXB", "CAI", "REF-1", "ORD", 7, 100f, " Ahmed ",
                null, " 077 ");
        ReissueHistoryRow reissued = new ReissueHistoryRow(at(2), "DXB", "CAI", "REF-2", "ORD", 2, 120f, null, null,
                "  ");

        assertThat(BookingRefunds.autoReissueHistory("REF-2", List.of(reissued))).isEmpty();
        List<AutoReissueHistory> history = BookingRefunds.autoReissueHistory("REF-2", List.of(original, reissued));
        assertThat(history).extracting(AutoReissueHistory::action).containsExactly("Original booking", "Auto Reissue");
        assertThat(history).extracting(AutoReissueHistory::current).containsExactly(false, true);
        assertThat(history.get(0).leadPassenger()).isEqualTo("Ahmed");
        assertThat(history.get(0).ticketNumber()).isEqualTo("077");
        assertThat(history.get(1).leadPassenger()).isNull();
        assertThat(history.get(1).ticketNumber()).isNull();
    }

    @Test
    void threeDecimalsRoundsLikeLegacyDecimalFormat() {
        assertThat(BookingRefunds.threeDecimals(0.0)).isZero();
        assertThat(BookingRefunds.threeDecimals(2.0 / 3)).isEqualTo(0.667);
    }

    private static CancellationRow cancellation(int passengerNo, int status, String creditNote, Timestamp created) {
        return new CancellationRow("RF", status, 2.5 * passengerNo + 2.5, 100.0, 97.5, created, creditNote,
                passengerNo);
    }

    private static Passenger passenger(int no, int type, int bookingStatus) {
        return new Passenger(1, "First" + no, "Last", 30, 0, 0, null, null, null, null, "", null, null, "REF",
                null, null, 1, null, 0, type, bookingStatus, no, "", null, null, null, false, false, false, no == 1);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static Timestamp at(int day) {
        return Timestamp.valueOf(LocalDateTime.of(2026, 12, day, 10, 0));
    }
}
