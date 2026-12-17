package com.odeysys.common.flight.model;

import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The extras the agent chose, signatures checked (see {@code SelectedExtrasService}): one entry per passenger, in the
 * order of the request. The same object prices, saves and sends the extras, so the three agree.
 */
public record SelectedExtras(List<PassengerExtras> passengers) {

    public static final SelectedExtras NONE = new SelectedExtras(List.of());

    public SelectedExtras {
        passengers = passengers == null ? List.of() : List.copyOf(passengers);
    }

    /** @param passengerRefId the supplier's passenger key from {@code ssr-quote} or {@code seat-map}, or null */
    public record PassengerExtras(String passengerRefId, PaxType type, boolean leadPassenger, List<BundleMeta> bundles,
                                  List<BaggageMeta> baggage, List<MealMeta> meals, List<SelectedSeat> seats) {

        /** Baggage, a meal or a seat of his own (bundles belong to the party). */
        public boolean hasOwn() {
            return !(baggage.isEmpty() && meals.isEmpty() && seats.isEmpty());
        }
    }

    /**
     * The fare bundles apply to the whole party, the frontend repeats them on every passenger: the lead passenger's
     * count (the first passenger's when none is marked as lead).
     */
    public List<BundleMeta> bundles() {
        return passengers.stream().filter(PassengerExtras::leadPassenger).findFirst()
                .or(() -> passengers.stream().findFirst()).map(PassengerExtras::bundles).orElse(List.of());
    }

    public boolean none() {
        return bundles().isEmpty() && !hasAncillaries();
    }

    /** Baggage, meal or seat (legacy {@code AncillaryHelper.isAncillariesOpted}). */
    public boolean hasAncillaries() {
        return passengers.stream().anyMatch(PassengerExtras::hasOwn);
    }

    /**
     * What the extras cost, agency currency (legacy {@code PassengerMapper.toObject} totals): the bundles for every
     * passenger of the flight, plus each passenger's baggage, meals and seats.
     */
    public BigDecimal total(FlightSearchQuery query) {
        BigDecimal total = BigDecimal.ZERO;
        for (BundleMeta bundle : bundles()) {
            for (PaxType type : PaxType.values()) {
                total = total.add(BigDecimal.valueOf(price(bundle, type))
                        .multiply(BigDecimal.valueOf(query.count(type))));
            }
        }
        for (PassengerExtras passenger : passengers) {
            for (BaggageMeta bag : passenger.baggage()) {
                total = total.add(amount(bag.amount()));
            }
            for (MealMeta meal : passenger.meals()) {
                total = total.add(amount(meal.mealCharge()));
            }
            for (SelectedSeat seat : passenger.seats()) {
                total = total.add(BigDecimal.valueOf(seat.price()));
            }
        }
        return total;
    }

    /** The same choice, whatever the prices. */
    public boolean sameSelection(SelectedExtras other) {
        return other != null && selection().equals(other.selection());
    }

    private List<String> selection() {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < passengers.size(); i++) {
            PassengerExtras p = passengers.get(i);
            String prefix = i + "|" + p.type() + "|" + p.passengerRefId() + "|";
            p.baggage().forEach(b -> keys.add(prefix + "bag|" + b.flightId() + "|" + b.ssrCode()));
            p.meals().forEach(m -> keys.add(prefix + "meal|" + m.flightId() + "|" + m.mealCode()));
            p.seats().forEach(s -> keys.add(prefix + "seat|" + s.segmentCode() + "|" + s.cellCode()));
        }
        bundles().forEach(b -> keys.add("bundle|" + b.flightId() + "|" + b.bundleCode()));
        return keys.stream().sorted().toList();
    }

    /** For one passenger of the type. */
    public static double price(BundleMeta bundle, PaxType type) {
        return switch (type) {
            case ADT -> bundle.adultTotalPrice();
            case CHD -> bundle.childTotalPrice();
            case INF -> bundle.infantTotalPrice();
        };
    }

    public static BigDecimal amount(String value) {
        return value == null || value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value.trim());
    }
}
