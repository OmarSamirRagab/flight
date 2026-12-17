package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.TripType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HoldBookingRowsBuilderTest {

    static final BookingAgent AGENT = new BookingAgent(7, "AGN1", "Best Travel", "BR1", "Main Branch", "11", "12",
            "67", "agent@x.com", 11, 12, "corr", "ODY", "node1");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 4, 10, 0);

    static PassengerInput adult() {
        return new PassengerInput(1, 1, 0, null, "Omar", "Samir", LocalDate.of(1990, 1, 1), "o@x.com", "20", "100",
                new PassengerInput.Document(1, "a1234567", LocalDate.of(2030, 1, 1)), "EG");
    }

    /** The test flight with tax lines on the adult fare. */
    static ConfirmedFlight withTaxes(ConfirmedFlight flight) {
        FlightOffer o = flight.offer();
        FlightOffer offer = new FlightOffer(o.supplierName(), o.supplierType(), o.credentialId(), o.refundableInfo(),
                o.journeys(), List.of(new FlightOffer.PaxFare(PaxType.ADT, 1, new BigDecimal("100"),
                new BigDecimal("20"), List.of(new FlightOffer.TaxItem("YQ", new BigDecimal("12.341")),
                new FlightOffer.TaxItem("EG", new BigDecimal("7.659"))))), o.price(), null, null, false, true,
                o.state(), o.pricing());
        return flight.withOffer(offer);
    }

    static HoldBookingRows build(ConfirmedFlight flight) {
        return HoldBookingRowsBuilder.build(new HoldBookingRowsBuilder.Input(flight, List.of(adult()), null, AGENT,
                "AGN1BESMAIORD261204ABCDEF", "ODY-BR-F261204ABCDEF", true, new BigDecimal("0.02"),
                new BigDecimal("1"), "67", NOW, SelectedExtras.NONE));
    }

    @Test
    void orderAndBookingAmountsComeFromTheConfirmedOffer() {
        HoldBookingRows rows = build(withTaxes(PaxTestFlights.oneWay("Svc", ConfirmedOfferFlags.NONE)));
        // selling 132, discount 4, agency markup 7, agent markup 5
        assertThat(rows.order()).containsEntry("ORDER_TOTAL", new BigDecimal("140")).containsEntry("ORDER_STATUS", 0)
                .containsEntry("AGENT_BOOKING_STATUS", 1).containsEntry("ORDER_TYPE", 0)
                .containsEntry("AGENCY_ID", "AGN1").containsEntry("BRANCH_ID", "BR1");
        assertThat(rows.book()).containsEntry("BOOKING_STATUS", 0).containsEntry("TRIP_TYPE", 1)
                .containsEntry("TOTAL_FLIGHT_FARE", new BigDecimal("120"))
                .containsEntry("TOTAL_ODEYSYS_FARE", new BigDecimal("128"))
                .containsEntry("TOTAL_AGENT_AMT_TO_RECEIVE", new BigDecimal("128"))
                .containsEntry("TOTAL_AGENCY_INVOICE_AMT", new BigDecimal("140"))
                .containsEntry("TOTAL_SUPPLIER_AMT_TO_PAY", new BigDecimal("120"))
                .containsEntry("EMAIL_NOTIFICATION", 1).containsEntry("RESPONSEID", "search-resp");
        assertThat(rows.segments()).hasSize(1);
        assertThat(rows.segments().getFirst()).containsEntry("BOOKER_CITY", "Egypt").containsEntry("DEAL_CODE", "")
                .containsEntry("CABIN_CLASS", 1).containsEntry("ADULT_BASE_FARE", new BigDecimal("100"));
        assertThat(rows.paxSegments().getFirst()).containsEntry("PAX_FLIGHT_FARE", new BigDecimal("120"));
        assertThat(rows.invoice()).containsEntry("SEARCH_PCC_ID", 42).containsEntry("TRANSACTION_ID", "0")
                .containsEntry("AGENCY_COMMISSION", BigDecimal.ZERO);
        assertThat(rows.productRef()).containsEntry("BOOKING_REF_NO", "ODY-BR-F261204ABCDEF");
        assertThat(rows.customer()).containsEntry("COUNTRY", "67").containsEntry("IDENTITY_TYPE", 1);
    }

    @Test
    void taxBreakupIsPerPassengerTypeRoundedUp() {
        HoldBookingRows rows = build(withTaxes(PaxTestFlights.oneWay("Svc", ConfirmedOfferFlags.NONE)));
        assertThat(rows.taxBreakup()).hasSize(2);
        assertThat(rows.taxBreakup().getFirst()).containsEntry("sg", 1).containsEntry("ts", 1)
                .containsEntry("pt", 0).containsEntry("tc", "YQ").containsEntry("am", 12.35).containsEntry("c", "EGP");
    }

    @Test
    void roundTripHasTwoSegmentsAndRepeatsPassengerSegmentsAndTaxes() {
        ConfirmedFlight rt = withTaxes(PaxTestFlights.flight("Svc", TripType.ROUND_TRIP,
                LocalDateTime.of(2027, 1, 10, 8, 0), ConfirmedOfferFlags.NONE, null, 1, 0, 0, "CAI", "JED", "JED", "CAI"));
        HoldBookingRows rows = build(rt);
        assertThat(rows.book()).containsEntry("TRIP_TYPE", 2).containsEntry("NO_OF_SEGMENT", 2)
                .containsEntry("RESPONSEID", null).containsEntry("TOTAL_FLIGHT_FARE", new BigDecimal("120"));
        assertThat(rows.segments()).extracting(s -> s.get("SEGMENT_TRIP_TYPE")).containsExactly(0, 1);
        assertThat(rows.segments().get(0)).containsEntry("AIRLINE_PNR", "").containsEntry("DEAL_CODE", null);
        assertThat(rows.segments().get(1)).containsEntry("AIRLINE_PNR", null).containsEntry("DEAL_CODE", "")
                .containsEntry("FLIGHT_FARE", new BigDecimal("120"));
        assertThat(rows.paxSegments()).extracting(r -> r.get("SEGMENT_REF_NO")).containsExactly(1, 2);
        assertThat(rows.legs()).extracting(r -> r.get("SEGMENT_REF_NO") + "/" + r.get("LEG_ORDER"))
                .containsExactly("1/1", "2/1");
        assertThat(rows.taxBreakup()).extracting(t -> t.get("sg")).containsExactly(1, 1, 2, 2);
        assertThat(rows.taxBreakup()).extracting(t -> t.get("ts")).containsExactly(1, 2, 3, 4);
    }

    @Test
    void multiCityHasOneSegmentPerJourneyAndNoAgencyCommission() {
        ConfirmedFlight mc = PaxTestFlights.flight("Svc", TripType.MULTI_CITY, LocalDateTime.of(2027, 1, 10, 8, 0),
                ConfirmedOfferFlags.NONE, null, 1, 0, 0, "CAI", "JED", "JED", "DXB", "DXB", "CAI");
        HoldBookingRows rows = build(mc);
        assertThat(rows.book()).containsEntry("TRIP_TYPE", 3).containsEntry("NO_OF_SEGMENT", 3)
                .containsEntry("ORIGIN", "CAI").containsEntry("DESTINATION", "CAI");
        assertThat(rows.segments()).extracting(s -> s.get("BOOKER_CITY")).containsOnly("Delhi");
        assertThat(rows.paxSegments()).hasSize(3);
        assertThat(rows.invoice()).containsEntry("AGENCY_COMMISSION", null);
        assertThat(rows.taxBreakup()).isEmpty();
    }

    @Test
    void tripHashIsLegacySha256OfLegsAndPassenger() {
        HoldBookingRows rows = build(PaxTestFlights.oneWay("Svc", ConfirmedOfferFlags.NONE));
        assertThat(rows.tripHashes()).containsExactly(HoldBookingRowsBuilder.sha256(
                "OneWay|CAI,JED,2027-01-10,08:00:00|OMAR,SAMIR,A1234567"));
    }

    @Test
    void orderIdAndBookingRefFormats() {
        assertThat(HoldBookingRowsBuilder.orderId(AGENT, "261204abcDEF")).isEqualTo("AGN1BESMAIORD261204ABCDEF");
        assertThat(HoldBookingRowsBuilder.bookingRef("ODY", "261204abcDEF")).isEqualTo("ODY-BR-F261204abcDEF");
    }

    @Test
    void forcedEmailReplacesPassengerEmail() {
        HoldBookingRows rows = HoldBookingRowsBuilder.build(new HoldBookingRowsBuilder.Input(
                PaxTestFlights.oneWay("Svc", ConfirmedOfferFlags.NONE), List.of(adult()), "agent@x.com", AGENT, "O",
                "B", false, BigDecimal.ONE, BigDecimal.ONE, null, NOW, SelectedExtras.NONE));
        Map<String, Object> pax = rows.passengers().getFirst();
        assertThat(pax).containsEntry("EMAIL_ID", "agent@x.com").containsEntry("LEAD_PASSENGER", 1)
                .containsEntry("AGE", 37);
    }
}
