package com.odeysys.common.flight.model;

import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;

import java.util.List;

/** The extras the agent chose, signatures checked (see {@code SelectedExtrasService}). */
public record SelectedExtras(List<PassengerExtras> passengers) {

    /** @param passengerRefId the supplier's passenger key from {@code ssr-quote} or {@code seat-map}, or null */
    public record PassengerExtras(String passengerRefId, PaxType type, boolean leadPassenger, List<BundleMeta> bundles,
                                  List<BaggageMeta> baggage, List<MealMeta> meals, List<SelectedSeat> seats) {
    }

    /**
     * The fare bundles apply to the whole party, the frontend repeats them on every passenger: the lead passenger's
     * count (the first passenger's when none is marked as lead).
     */
    public List<BundleMeta> bundles() {
        return passengers.stream().filter(PassengerExtras::leadPassenger).findFirst()
                .or(() -> passengers.stream().findFirst()).map(PassengerExtras::bundles).orElse(List.of());
    }

    public boolean isEmpty() {
        return bundles().isEmpty() && !hasAncillaries();
    }

    /** Baggage, meal or seat (legacy {@code AncillaryHelper.isAncillariesOpted}). */
    public boolean hasAncillaries() {
        return passengers.stream().anyMatch(p -> p.type() != PaxType.INF
                && !(p.baggage().isEmpty() && p.meals().isEmpty() && p.seats().isEmpty()));
    }

    /**
     * What the extras cost, agency currency (legacy {@code PassengerMapper.toObject} totals, in {@code double} like
     * legacy): the bundles for every passenger of the flight, plus each passenger's baggage, meals and seats.
     */
    public double total(FlightSearchQuery query) {
        double total = 0;
        for (BundleMeta bundle : bundles()) {
            total += bundle.adultTotalPrice() * query.count(PaxType.ADT)
                    + bundle.childTotalPrice() * query.count(PaxType.CHD)
                    + bundle.infantTotalPrice() * query.count(PaxType.INF);
        }
        for (PassengerExtras passenger : passengers) {
            for (BaggageMeta bag : passenger.baggage()) {
                total += amount(bag.amount());
            }
            for (MealMeta meal : passenger.meals()) {
                total += amount(meal.mealCharge());
            }
            for (SelectedSeat seat : passenger.seats()) {
                total += seat.price();
            }
        }
        return total;
    }

    private static double amount(String value) {
        return value == null || value.isBlank() ? 0 : Double.parseDouble(value);
    }
}
