package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAmounts;
import com.odeysys.common.bookingdetails.model.RefundAmounts.Share;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundBooking.Ticket;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Amounts of a void and of an online refund: port of legacy {@code RefundRuleEngineService},
 * {@code VoidTicketServiceImpl.buildVoidRequest} and {@code AutoRefundServiceImpl.buildAutomaticRefundRequest}. Pure:
 * everything was read before the supplier was called, so nothing here can fail once the tickets are cancelled.
 */
final class RefundCalculator {

    private static final int SINGLE_AMOUNT = 1;
    private static final int SCALE = 3;

    private RefundCalculator() {
    }

    /** Booking amount minus discount minus the void charge; the charge is carried by the first passenger. */
    static RefundAmounts ofVoid(RefundBooking booking, List<Integer> passengerNos, ChargeRule rule) {
        BigDecimal paid = bookingAmount(booking, passengerNos);
        BigDecimal discount = discount(booking, passengerNos).max(BigDecimal.ZERO).min(paid);
        BigDecimal discounted = paid.subtract(discount);
        BigDecimal charge = charge(booking, passengerNos, rule).min(discounted);
        BigDecimal refund = discounted.subtract(charge).max(BigDecimal.ZERO);
        Map<Integer, BigDecimal> fares = perPassenger(booking, Ticket::fare);
        Map<Integer, BigDecimal> discounts = perPassenger(booking, Ticket::discount);
        List<Share> shares = new ArrayList<>();
        for (Integer passengerNo : passengerNos) {
            BigDecimal fare = fares.getOrDefault(passengerNo, BigDecimal.ZERO);
            BigDecimal ownDiscount = discounts.getOrDefault(passengerNo, BigDecimal.ZERO).max(BigDecimal.ZERO)
                    .min(fare);
            BigDecimal ownCharge = shares.isEmpty() ? charge : BigDecimal.ZERO;
            shares.add(new Share(passengerNo, type(booking, passengerNo), fare, ownDiscount, BigDecimal.ZERO,
                    ownCharge, fare.subtract(ownDiscount).subtract(ownCharge).max(BigDecimal.ZERO)));
        }
        // Legacy credits a void from the saved request, whose amounts have 2 decimals.
        BigDecimal gross = refund.setScale(2, RoundingMode.HALF_UP).add(charge.setScale(2, RoundingMode.HALF_UP));
        return new RefundAmounts(paid, discount, BigDecimal.ZERO, charge, refund, gross, shares);
    }

    /**
     * What the supplier gives back minus the discount and the cancellation charge.
     *
     * @param processed refunded by the supplier, in the booking currency
     * @param penalty   kept by the supplier, in the booking currency
     */
    static RefundAmounts ofRefund(RefundBooking booking, List<Integer> passengerNos, ChargeRule rule,
                                  BigDecimal processed, BigDecimal penalty) {
        BigDecimal paid = bookingAmount(booking, passengerNos);
        BigDecimal discount = discount(booking, passengerNos);
        Map<Integer, BigDecimal> ownCharges = charges(booking, passengerNos, rule);
        BigDecimal charge = sum(ownCharges.values());
        BigDecimal refund = processed.subtract(discount).subtract(charge).max(BigDecimal.ZERO);

        Map<Integer, BigDecimal> fares = perPassenger(booking, Ticket::fare);
        Map<Integer, BigDecimal> bookings = split(paid, passengerNos, fares);
        Map<Integer, BigDecimal> discounts = split(discount, passengerNos, perPassenger(booking, Ticket::discount));
        Map<Integer, BigDecimal> chargeShares = split(charge, passengerNos, ownCharges);
        Map<Integer, BigDecimal> penalties = split(penalty, passengerNos, fares);
        Map<Integer, BigDecimal> returned = split(processed, passengerNos, fares);
        Map<Integer, BigDecimal> net = new HashMap<>();
        passengerNos.forEach(no -> net.put(no, returned.get(no).subtract(discounts.get(no))
                .subtract(chargeShares.get(no)).max(BigDecimal.ZERO)));
        Map<Integer, BigDecimal> refunds = split(refund, passengerNos, net);
        List<Share> shares = passengerNos.stream().map(no -> new Share(no, type(booking, no), bookings.get(no),
                discounts.get(no), penalties.get(no), chargeShares.get(no), refunds.get(no))).toList();
        return new RefundAmounts(paid, discount, penalty, charge, refund, processed.subtract(discount), shares);
    }

    /** The whole booking with its extras when every passenger is selected, else the passengers' own fares. */
    static BigDecimal bookingAmount(RefundBooking booking, Collection<Integer> passengerNos) {
        if (isEveryPassenger(booking, passengerNos)) {
            return round(booking.extras().stream().map(SsrRow::ssrAmount).map(BigDecimal::valueOf)
                    .reduce(orZero(booking.money().total()), BigDecimal::add));
        }
        return round(sumOf(perPassenger(booking, Ticket::fare), passengerNos));
    }

    static BigDecimal discount(RefundBooking booking, Collection<Integer> passengerNos) {
        return isEveryPassenger(booking, passengerNos) ? orZero(booking.money().discount())
                : round(sumOf(perPassenger(booking, Ticket::discount), passengerNos));
    }

    static BigDecimal charge(RefundBooking booking, Collection<Integer> passengerNos, ChargeRule rule) {
        return sum(charges(booking, passengerNos, rule).values());
    }

    /** By passenger number; a single amount is put on the first passenger. */
    static Map<Integer, BigDecimal> charges(RefundBooking booking, Collection<Integer> passengerNos, ChargeRule rule) {
        TreeMap<Integer, BigDecimal> charges = new TreeMap<>();
        if (rule.leviedBy() == null) {
            return charges;
        }
        boolean singleAmount = rule.leviedBy() == SINGLE_AMOUNT;
        for (PassengerRow passenger : booking.passengers()) {
            if (passengerNos.contains(passenger.passengerNo())) {
                charges.putIfAbsent(passenger.passengerNo(), singleAmount ? BigDecimal.ZERO
                        : round(orZero(ofType(rule, passenger.passengerType()))));
            }
        }
        if (singleAmount && !charges.isEmpty()) {
            charges.put(charges.firstKey(), round(orZero(rule.adult())));
        }
        return charges;
    }

    private static BigDecimal ofType(ChargeRule rule, int passengerType) {
        return switch (passengerType) {
            case 0 -> rule.adult();
            case 1 -> rule.child();
            case 2 -> rule.infant();
            default -> BigDecimal.ZERO;
        };
    }

    /**
     * Shares {@code total} in proportion to the weights, equally without any. The last passenger takes the rounding
     * remainder, so the shares always add up.
     */
    static Map<Integer, BigDecimal> split(BigDecimal total, List<Integer> passengerNos,
                                          Map<Integer, BigDecimal> weights) {
        BigDecimal totalWeight = passengerNos.stream().map(no -> weight(weights, no))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<Integer, BigDecimal> shares = new HashMap<>();
        BigDecimal left = total;
        for (int i = 0; i < passengerNos.size(); i++) {
            Integer passengerNo = passengerNos.get(i);
            BigDecimal share;
            if (i == passengerNos.size() - 1) {
                share = left;
            } else if (totalWeight.signum() == 0) {
                share = total.divide(BigDecimal.valueOf(passengerNos.size()), SCALE, RoundingMode.HALF_UP);
            } else {
                share = total.multiply(weight(weights, passengerNo)).divide(totalWeight, SCALE, RoundingMode.HALF_UP);
            }
            shares.put(passengerNo, share);
            left = left.subtract(share);
        }
        return shares;
    }

    private static BigDecimal weight(Map<Integer, BigDecimal> weights, Integer passengerNo) {
        return weights.getOrDefault(passengerNo, BigDecimal.ZERO).max(BigDecimal.ZERO);
    }

    /** One ticket row per passenger: every row repeats the whole-itinerary amount. */
    private static Map<Integer, BigDecimal> perPassenger(RefundBooking booking, Function<Ticket, BigDecimal> amount) {
        Map<Integer, BigDecimal> amounts = new HashMap<>();
        booking.tickets().forEach(t -> amounts.putIfAbsent(t.passengerNo(), orZero(amount.apply(t))));
        return amounts;
    }

    private static boolean isEveryPassenger(RefundBooking booking, Collection<Integer> passengerNos) {
        return booking.passengers().stream().allMatch(p -> passengerNos.contains(p.passengerNo()));
    }

    private static int type(RefundBooking booking, int passengerNo) {
        return booking.passenger(passengerNo).map(PassengerRow::passengerType).orElse(0);
    }

    private static BigDecimal sumOf(Map<Integer, BigDecimal> amounts, Collection<Integer> passengerNos) {
        return passengerNos.stream().map(no -> amounts.getOrDefault(no, BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal sum(Collection<BigDecimal> amounts) {
        return round(amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal round(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
