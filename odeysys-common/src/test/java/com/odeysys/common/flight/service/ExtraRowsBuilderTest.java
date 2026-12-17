package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.HoldBookingRows.ExtraRow;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SelectedExtras.PassengerExtras;
import com.odeysys.common.flight.model.TripType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The saved rows of the chosen extras and the booking amounts they are part of. */
class ExtraRowsBuilderTest {

    static BaggageMeta bag(String code, String amount, double actual, boolean perSegment, String flightId,
                           String origin, String destination) {
        return new BaggageMeta(null, 0, null, amount, false, null, null, null, null, code, "20 KG", actual, null, null,
                null, null, 1, 0, origin, destination, perSegment, flightId, 99, "sig");
    }

    static SelectedSeat seat(String code, double price, String segment, String origin, String destination) {
        return new SelectedSeat("c", code, price, origin, destination, segment, "AvailablePaid",
                List.of("Window", "Exit"), "sig", "Z", 99);
    }

    static MealMeta meal(String code, String charge, double actual, String segment, String origin,
                         String destination) {
        return new MealMeta(code, "Meal", charge, "Meal", 1, null, null, null, null, null, null, null, null,
                origin + "/" + destination, null, null, null, origin, destination, null, actual, segment, 99, "sig");
    }

    static BundleMeta bundle(String code, String journey, String origin, String destination) {
        return new BundleMeta(50, 0, 0, 40, 0, 0, 10, 0, 0, code, "Plus", origin, destination, List.of("Bag", "Seat"),
                journey, 99, "sig");
    }

    static PassengerExtras passenger(String ref, PaxType type, boolean lead, List<BundleMeta> bundles,
                                     List<BaggageMeta> bags, List<SelectedSeat> seats) {
        return new PassengerExtras(ref, type, lead, bundles, bags, List.of(), seats);
    }

    private static HoldBookingRows rows(ConfirmedFlight flight, SelectedExtras extras, PassengerInput... passengers) {
        return HoldBookingRowsBuilder.build(new HoldBookingRowsBuilder.Input(flight, List.of(passengers), null,
                HoldBookingRowsBuilderTest.AGENT, "ORD", "REF", false, BigDecimal.ONE, BigDecimal.ONE, null,
                HoldBookingRowsBuilderTest.NOW, extras));
    }

    private static String describe(ExtraRow row) {
        var c = row.columns();
        return c.get("PASSENGER_NO") + ":" + c.get("SEGMENT_REF_NO") + "/" + c.get("LEG_NO") + " #" + c.get("SSR_NO")
                + " type" + c.get("SSR_TYPE") + " " + row.code() + " "
                + ((BigDecimal) c.get("SSR_AMOUNT")).stripTrailingZeros().toPlainString();
    }

    @Test
    void aRoundTripWithChildAndInfantSavesWhatItCosts() {
        ConfirmedFlight flight = PaxTestFlights.flight("FlyNas", TripType.ROUND_TRIP,
                LocalDateTime.of(2027, 1, 10, 8, 0), ConfirmedOfferFlags.NONE, null, 1, 1, 1, "CAI", "JED", "JED",
                "CAI");
        List<BundleMeta> bundles = List.of(bundle("OUT", "J1", "CAI", "JED"), bundle("BACK", "J2", "JED", "CAI"));
        SelectedExtras extras = new SelectedExtras(List.of(
                new PassengerExtras("T1", PaxType.ADT, true, bundles,
                        List.of(bag("B20", "20.50", 2, false, "J2", "JED", "CAI")),
                        List.of(meal("VGML", "5.25", 0.5, "S1", "CAI", "JED")), List.of()),
                passenger("T2", PaxType.CHD, false, bundles, List.of(),
                        List.of(seat("1A", 10, "S2", "JED", "CAI"))),
                passenger(null, PaxType.INF, false, bundles, List.of(), List.of())));
        PassengerInput adult = HoldBookingRowsBuilderTest.adult();
        PassengerInput child = new PassengerInput(2, 2, 4, null, "Kid", "Samir", null, null, null, null, null, "EG");
        PassengerInput infant = new PassengerInput(3, 3, 5, 1, "Baby", "Samir", null, null, null, null, null, "EG");

        HoldBookingRows rows = rows(flight, extras, adult, child, infant);

        assertThat(rows.extras()).extracting(ExtraRowsBuilderTest::describe).containsExactly(
                "1:2/1 #1 type0 B20 20.5", "1:1/1 #2 type1 VGML 5.25", "1:1/1 #3 type3 OUT 50",
                "1:2/1 #4 type3 BACK 50", "2:2/1 #1 type2 1A 10", "2:1/1 #2 type3 OUT 40", "2:2/1 #3 type3 BACK 40",
                "3:1/1 #1 type3 OUT 10", "3:2/1 #2 type3 BACK 10");
        // 2 x (50 + 40 + 10) + 20.50 + 5.25 + 10
        assertThat(rows.extrasTotal()).isEqualByComparingTo("235.75");
        assertThat(rows.extras().get(4).columns()).containsEntry("DESCRIPTION", "AvailablePaid - (Window, Exit)")
                .containsEntry("CURRENCY", "EGP").containsEntry("BOOKING_STATUS", 0);
        assertThat(rows.extras().get(2).columns()).containsEntry("DESCRIPTION", "[Bag, Seat]");
        // selling 132 - 4 + agency 7 + agent 5
        assertThat((BigDecimal) rows.order().get("ORDER_TOTAL")).isEqualByComparingTo("375.75");
        assertThat((BigDecimal) rows.book().get("TOTAL_AGENT_AMT_TO_RECEIVE")).isEqualByComparingTo("363.75");
        assertThat((BigDecimal) rows.book().get("TOTAL_AGENCY_INVOICE_AMT")).isEqualByComparingTo("375.75");
        assertThat((BigDecimal) rows.book().get("TOTAL_ODEYSYS_FARE")).isEqualByComparingTo("128");
        assertThat((BigDecimal) rows.invoice().get("ODEYSYS_FARE")).isEqualByComparingTo("363.75");
        // supplier currency: bag 2 + meal 0.5 + seat 10
        assertThat((BigDecimal) rows.invoice().get("SSR_AMOUNT")).isEqualByComparingTo("12.5");
        assertThat((BigDecimal) rows.invoice().get("SUPPLIER_AMT_TO_PAY")).isEqualByComparingTo("132.5");
    }

    @Test
    void anExtraOfAnotherRouteRefusesTheBooking() {
        ConfirmedFlight flight = PaxTestFlights.oneWay("FlyNas", ConfirmedOfferFlags.NONE);
        SelectedExtras extras = new SelectedExtras(List.of(passenger("T1", PaxType.ADT, true, List.of(), List.of(),
                List.of(seat("1A", 10, "S9", "JED", "DXB")))));
        assertThatThrownBy(() -> rows(flight, extras, HoldBookingRowsBuilderTest.adult()))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }

    @Test
    void morePassengersThanTheFlightWasConfirmedForAreRefusedWithBundles() {
        ConfirmedFlight flight = PaxTestFlights.oneWay("FlyNas", ConfirmedOfferFlags.NONE);
        PassengerExtras p = passenger("T1", PaxType.ADT, true, List.of(bundle("OUT", "J1", "CAI", "JED")), List.of(),
                List.of());
        assertThatThrownBy(() -> rows(flight, new SelectedExtras(List.of(p, p)), HoldBookingRowsBuilderTest.adult()))
                .isInstanceOf(LegacyErrorModelException.class);
    }
}
