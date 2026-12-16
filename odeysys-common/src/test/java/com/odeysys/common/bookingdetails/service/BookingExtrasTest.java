package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.Costing;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.Note;
import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.EmdInfo;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AmountRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.EmdRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.Fares;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.NoteRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;
import com.odeysys.common.user.model.User;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Costing, passenger extras and notes of the booking-details page. */
class BookingExtrasTest {

    private static final Timestamp DAY_1 = Timestamp.valueOf("2026-12-20 00:00:00");
    private static final Timestamp DAY_2 = Timestamp.valueOf("2026-12-27 00:00:00");
    private static final List<SegmentRow> SEGMENTS = List.of(segment(1, "DXB", "CAI", DAY_1, 2),
            segment(2, "CAI", "DXB", DAY_2, 2));
    private static final List<PassengerRow> PASSENGERS = List.of(passenger(1, 0, "Ahmed"), passenger(2, 1, "Mona"));
    private static final List<PaxSegmentRow> PAX_SEGMENTS = List.of(
            paxSegment(1, 1, 120.0, 2, "{=}"), paxSegment(1, 2, 90.0, 8, null),
            paxSegment(2, 1, 999.0, 2, "{EK=123}"));
    private static final List<LegRow> LEGS = List.of(leg(1, "911"), leg(2, "912"));
    private static final List<SsrRow> SSRS = List.of(ssr(1, 1, 0, 50.0, "20KG"), ssr(1, 2, 1, 10.0, "Meal"),
            ssr(1, 3, 3, 7.0, "[Bundle]"), ssr(2, 4, 3, 7.0, "[Bundle]"), ssr(1, 5, 4, 3.0, "Fee"));

    @Test
    void costingWithMarkdownChargesDiscountsAndExtras() {
        Costing costing = costing(1);

        assertThat(costing.description()).isEqualTo("DXB - CAI - DXB");
        assertThat(costing.tripStartDate()).isEqualTo(DAY_1);
        assertThat(costing.totalBookedCount()).isEqualTo(2);
        assertThat(costing.passengerCostingList()).hasSize(2);
        // first journey only: base 100+5+2-1 less branch 4; agency share (20+10)/2 = 15; fare 120
        assertThat(costing.passengerCostingList().getFirst()).satisfies(p -> {
            assertThat(p.passengerInfo()).isEqualTo("1ADT");
            assertThat(p.netBaseFare()).isEqualTo(102.0);
            assertThat(p.grossBaseFare()).isEqualTo(121.0);
            assertThat(p.netTax()).isEqualTo(14.0);
            assertThat(p.grossTax()).isZero();
            assertThat(p.totalAmount()).isEqualTo(139.0);
        });
        assertThat(costing.passengerCostingList().get(1).totalAmount()).isEqualTo(109.0);
        // charges 30 + 8, discounts 5 + 2, fares 139 + 109, extras 67 (the bundle fare charge is apart)
        assertThat(costing.totalBookingAmt()).isEqualTo(346.0);
        assertThat(costing.totalSalesAmt()).isEqualTo(346.0);
        assertThat(costing.totalBookingNetAmt()).isEqualTo(330.0);
        assertThat(costing.totalPaidBookingAmount()).isEqualTo(316.0);
        assertThat(costing.totalUnpaidChargeAmount()).isEqualTo(30.0);
        assertThat(costing.totalPaidChargeAmount()).isEqualTo(8.0);
        assertThat(costing.totalUnpaidDiscountAmount()).isEqualTo(5.0);
        assertThat(costing.totalPaidDiscountAmount()).isEqualTo(2.0);
        assertThat(costing.ssrAmt()).isEqualTo(67.0);
        assertThat(costing.bundleAmt()).isEqualTo(3.0);
        assertThat(costing.bundleServiceCharge()).isEqualTo(1);
        assertThat(costing.totalProfitAmt()).isNull();
    }

    @Test
    void branchMarkupIsAddedToTheFareWithoutMarkdown() {
        assertThat(costing(0).passengerCostingList().getFirst()).satisfies(p -> {
            assertThat(p.netBaseFare()).isEqualTo(110.0);
            assertThat(p.grossBaseFare()).isEqualTo(125.0);
            assertThat(p.totalAmount()).isEqualTo(135.0);
        });
    }

    @Test
    void costingDescriptionFollowsTheTripType() {
        assertThat(BookingCosting.description(1, SEGMENTS)).isEqualTo("CAI - DXB");
        assertThat(BookingCosting.description(3, SEGMENTS)).isEqualTo("DXB - CAI - CAI - DXB");
        assertThat(BookingCosting.description(2, List.of())).isNull();
    }

    @Test
    void passengerExtras() {
        PassengerInfo info = info(2, SEGMENTS);

        assertThat(info.passengerInfoList()).hasSize(2);
        assertThat(info.passengerInfoList().getFirst()).satisfies(p -> {
            assertThat(p.frequentlyFlyerNumber()).isEqualTo("EK - 123");
            assertThat(p.flightNoList()).containsExactly("MS 911", "MS 912");
            assertThat(p.paxSegmentList()).hasSize(2);
            assertThat(p.passengerSSrList()).extracting(PassengerInfo.Ssr::ssrType).containsExactly(1, 4);
            assertThat(p.passengerSSrList().getFirst().flightNo()).isEqualTo("MS 911");
            assertThat(p.passengerSSrList().getFirst().emdInfo()).containsExactly(new EmdInfo("EMD-1", "TKT-1"));
        });
        assertThat(info.passengerSSrSummary().mealValue()).hasToString("10.00");
        assertThat(info.passengerSSrSummary().bundleValue()).hasToString("7.00");
        assertThat(info.passengerSSrSummary().seatValue()).hasToString("0.00");
        assertThat(info.baggageMap()).containsOnlyKeys("Ahmed Hassan");
        assertThat(info.baggageMap().get("Ahmed Hassan")).singleElement().satisfies(b -> {
            assertThat(b.originDestination()).isEqualTo("DXB-CAI");
            assertThat(b.baggage()).isEqualTo("20KG AED 50.0");
            assertThat(b.departure()).isTrue();
            assertThat(b.arrival()).isFalse();
        });
    }

    @Test
    void cancelledPassengersAreHiddenInAPartlyCancelledBooking() {
        assertThat(info(9, SEGMENTS).passengerInfoList()).extracting(PassengerInfo.ConfirmPassenger::firstName)
                .containsExactly("Ahmed");
        assertThat(info(30, List.of(segment(1, "DXB", "CAI", DAY_1, 8))).passengerInfoList()).hasSize(2);
    }

    @Test
    void notesAreSortedNamedAndCorrected() {
        User mona = mock(User.class);
        when(mona.getFirstName()).thenReturn("Mona");
        Timestamp created = Timestamp.valueOf("2026-12-16 10:00:05.7");
        List<NoteRow> sorted = BookingNotes.sorted(List.of(
                new NoteRow(1, 1, "old", created, 42, DAY_1, 0, "R", 2),
                new NoteRow(2, 1, "PNR Number: null", created, 0, DAY_2, 0, "R", 2),
                new NoteRow(3, 1, null, created, 43, null, 1, "R", 2)));

        List<Note> notes = BookingNotes.notes(sorted, "ABC123", 42,
                id -> id == 42 ? Optional.of(mona) : Optional.empty());

        assertThat(notes).extracting(Note::noteId).containsExactly(3, 2, 1);
        assertThat(notes).extracting(Note::createdByName).containsExactly("-", "System", "Mona ");
        assertThat(notes).extracting(Note::noteText).containsExactly("", "PNR Number: ABC123", "old");
        assertThat(notes).extracting(Note::showDeleteBtn).containsExactly(false, false, true);
        assertThat(notes.getFirst().creationTime().getTime())
                .isEqualTo(Timestamp.valueOf("2026-12-16 10:00:05").getTime());
    }

    private static Costing costing(int markDownFlag) {
        return BookingCosting.costing(book(2), SEGMENTS, PASSENGERS, PAX_SEGMENTS,
                List.of(new InvoiceRow(7, "INV", 1, 20, 10, markDownFlag, 0)),
                BookingPassengerExtras.withoutRepeatedBundles(SSRS),
                List.of(new AmountRow(30.0, 3), new AmountRow(8.0, 1), new AmountRow(null, 1)),
                List.of(new AmountRow(5.0, 4), new AmountRow(2.0, 3))).costingInfo();
    }

    private static PassengerInfo info(int status, List<SegmentRow> segments) {
        return BookingPassengerExtras.passengerInfo(book(status), segments, LEGS, PASSENGERS, PAX_SEGMENTS,
                BookingPassengerExtras.withoutRepeatedBundles(SSRS),
                List.of(new EmdRow(7, 1, 1, 1, 2, "EMD-1", "TKT-1")));
    }

    private static FlightBookRow book(int status) {
        return new FlightBookRow(7, "R", "O", "A", "B", "DXB", "DXB", 2, 2, status, 1, "AED", null, DAY_1, 55, "AJet",
                false, null);
    }

    private static SegmentRow segment(int no, String origin, String destination, Timestamp date, int status) {
        return new SegmentRow(7, no, origin, destination, date, "Y", 1, "ABC123", null, null, status);
    }

    private static LegRow leg(int segment, String flightNo) {
        return new LegRow(7, segment, 1, "A", "B", null, null, null, null, "MS", flightNo, null, null, null, 0, "Y",
                null, null);
    }

    private static PassengerRow passenger(int no, int type, String firstName) {
        return new PassengerRow(7, "R", no, 1, firstName, null, "Hassan", 30, 1, type, no == 1 ? 1 : 0, null, null,
                null, null, null, 1, "EG", null, 0, 0, 0, null);
    }

    private static PaxSegmentRow paxSegment(int segment, int passenger, double fare, int status, String flyer) {
        return new PaxSegmentRow(7, segment, passenger, "T", status, fare, flyer,
                new Fares(100.0, 5.0, 2.0, 1.0, 14.0, 4.0));
    }

    /** An extra of passenger 1 on journey 1. */
    private static SsrRow ssr(int leg, int no, int type, double amount, String text) {
        return new SsrRow(7, 1, 1, leg, no, "CODE", type, amount, text, "AED");
    }
}
