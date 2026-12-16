package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAmounts;
import com.odeysys.common.bookingdetails.model.RefundAmounts.Share;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.error.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.odeysys.common.bookingdetails.service.RefundFixtures.amount;
import static com.odeysys.common.bookingdetails.service.RefundFixtures.booking;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Expected values worked out by hand from the legacy formulas. */
class RefundCalculatorTest {

    private static final ChargeRule PER_PASSENGER = new ChargeRule(2, amount("40"), amount("25.5"), null);
    private static final ChargeRule ONE_AMOUNT = new ChargeRule(1, amount("60"), amount("1"), amount("1"));

    private final RefundBooking booking = booking("AJet");

    @Test
    void voidOfEveryPassengerCreditsTheBookingWithExtrasMinusDiscountAndCharge() {
        RefundAmounts amounts = RefundCalculator.ofVoid(booking, List.of(1, 2, 3), PER_PASSENGER);

        assertAmounts(amounts, "1850", "50", "0", "65.5", "1734.5", "1800");
        // The first passenger carries the charge; the extras are in the totals only.
        assertShares(amounts, Share::booking, "1000", "700", "100");
        assertShares(amounts, Share::discount, "30", "20", "0");
        assertShares(amounts, Share::charge, "65.5", "0", "0");
        assertShares(amounts, Share::refund, "904.5", "680", "100");
    }

    @Test
    void voidOfSomePassengersCountsTheirFareOnce() {
        assertAmounts(RefundCalculator.ofVoid(booking, List.of(2, 3), ONE_AMOUNT),
                "800", "20", "0", "60", "720", "780");
    }

    @Test
    void aVoidNeverChargesMoreThanWasPaid() {
        assertAmounts(RefundCalculator.ofVoid(booking, List.of(3), new ChargeRule(1, amount("500"), null, null)),
                "100", "0", "0", "100", "0", "100");
    }

    @Test
    void refundCreditsTheSupplierAmountMinusDiscountAndCharge() {
        RefundAmounts amounts = RefundCalculator.ofRefund(booking, List.of(1, 2, 3), PER_PASSENGER, amount("1500"),
                amount("350"));

        assertAmounts(amounts, "1850", "50", "350", "65.5", "1384.5", "1450");
        assertShares(amounts, Share::booking, "1027.778", "719.444", "102.778");
        assertShares(amounts, Share::discount, "30", "20", "0");
        assertShares(amounts, Share::charge, "40", "25.5", "0");
        assertShares(amounts, Share::penalty, "194.444", "136.111", "19.445");
        // 833.333-70, 583.333-45.5 and 83.334 add up to the refund already.
        assertShares(amounts, Share::refund, "763.333", "537.833", "83.334");
    }

    @Test
    void refundIsNeverNegative() {
        assertAmounts(RefundCalculator.ofRefund(booking, List.of(1), PER_PASSENGER, amount("50"), amount("950")),
                "1000", "30", "950", "40", "0", "20");
    }

    @Test
    void noRuleChargesNothingAndOneAmountGoesToTheFirstPassenger() {
        assertThat(RefundCalculator.charge(booking, List.of(1, 2), ChargeRule.NONE)).isZero();
        assertThat(RefundCalculator.charges(booking, List.of(3, 2), ONE_AMOUNT))
                .isEqualTo(Map.of(2, amount("60.000"), 3, BigDecimal.ZERO));
    }

    @Test
    void splitIsEqualWithoutWeightsAndTheLastTakesTheRemainder() {
        assertThat(RefundCalculator.split(amount("100"), List.of(1, 2, 3), Map.of()))
                .isEqualTo(Map.of(1, amount("33.333"), 2, amount("33.333"), 3, amount("33.334")));
    }

    @Test
    void voidSelection() {
        RefundBooking oneCancelled = booking("AJet", 8);
        assertRefused(() -> VoidPassengerChecks.noDuplicates(List.of(1, 2, 1)),
                "Passenger(s) [1] are selected more than once. Select each passenger once and try again.");
        assertRefused(() -> VoidPassengerChecks.inBooking(booking, List.of(9, 1, 7)),
                "Passengers [7, 9] are not in booking R1.");
        assertRefused(() -> VoidPassengerChecks.voidable(oneCancelled, List.of(1, 2)),
                "Passenger(s) [1] are already cancelled and cannot be voided. Please deselect them and try again.");
        assertRefused(() -> VoidPassengerChecks.allSelected(oneCancelled, List.of(2)),
                "A void must include all passengers of the booking. Please also select passenger(s) [3] and try again.");
        assertThatCode(() -> VoidPassengerChecks.allSelected(oneCancelled, List.of(2, 3))).doesNotThrowAnyException();
    }

    private static void assertRefused(Runnable check, String message) {
        assertThatThrownBy(check::run).isInstanceOf(BadRequestException.class).hasMessage(message);
    }

    private static void assertAmounts(RefundAmounts a, String... expected) {
        assertValues(List.of(a.booking(), a.discount(), a.penalty(), a.charge(), a.refund(), a.gross()), expected);
    }

    private static void assertShares(RefundAmounts amounts, Function<Share, BigDecimal> part, String... expected) {
        assertValues(amounts.shares().stream().map(part).toList(), expected);
    }

    private static void assertValues(List<BigDecimal> values, String... expected) {
        assertThat(values).usingElementComparator(BigDecimal::compareTo)
                .containsExactlyElementsOf(Arrays.stream(expected).map(BigDecimal::new).toList());
    }
}
