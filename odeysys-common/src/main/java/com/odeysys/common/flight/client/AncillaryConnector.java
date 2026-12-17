package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Extras the supplier sells with a confirmed offer. Read-only calls: nothing is booked. */
public interface AncillaryConnector {

    boolean supports(SupplierAccount account);

    Answer<List<JourneyBundles>> bundles(SupplierAccount account, Call call);

    /** Every segment of the trip. */
    Answer<SeatMap> seatMap(SupplierAccount account, Call call);

    /** Baggage and meals per passenger. */
    Answer<Ancillaries> ancillaries(SupplierAccount account, Call call, TripType tripType);

    /**
     * @param responseId     supplier response id of the latest step
     * @param offerId        supplier offer id of the latest step
     * @param agencyCurrency prices are converted to it
     */
    record Call(SupplierOfferState offer, String responseId, String offerId, List<SelectedBundle> selectedBundles,
                String agencyCurrency, String correlationId) {
    }

    /** @param journeyId the supplier's journey id */
    record SelectedBundle(String journeyId, String bundleCode) {
    }

    /**
     * @param rejection the supplier's reason when it refused the call (shown to the agent), else null
     * @param failure   why there is no usable answer (for the log), else null
     */
    record Answer<T>(T value, String rejection, String failure) {

        public static <T> Answer<T> of(T value) {
            return new Answer<>(value, null, null);
        }

        public static <T> Answer<T> rejected(String reason) {
            return new Answer<>(null, reason, null);
        }

        public static <T> Answer<T> failed(String reason) {
            return new Answer<>(null, null, reason);
        }
    }

    /** The bundles of one journey, in the supplier's journey order. */
    record JourneyBundles(String journeyId, String origin, String destination, List<Bundle> bundles) {
    }

    /** @param prices by passenger type code ({@code ADT}, {@code CHD}, {@code INF}) */
    record Bundle(String code, String name, List<String> includedServices, Map<String, BundlePrice> prices) {
    }

    /** One passenger, agency currency, two decimals: what is shown, charged and saved (legacy did not round). */
    record BundlePrice(double total, double tax, double fee) {
    }

    /** @param fareCheckRequired the supplier wants the fare checked with the chosen extras before booking */
    record Ancillaries(String offerId, String responseId, boolean fareCheckRequired,
                       List<AncillaryPassenger> passengers) {
    }

    /** @param type {@code ADT}, {@code CHD} or {@code INF}; the return lists are filled on a round trip only */
    record AncillaryPassenger(String passengerRefId, String type, String firstName, String middleName, String lastName,
                              List<Bag> onwardBags, List<Bag> returnBags, List<MealOffer> onwardMeals,
                              List<MealOffer> returnMeals) {
    }

    /**
     * @param flightId     the supplier's segment id when {@code perSegment}, else its journey id
     * @param amount       agency currency, two decimals; @param actualAmount supplier currency
     */
    record Bag(String flightId, boolean perSegment, String origin, String destination, String name, String code,
               String description, String amount, double actualAmount, int available) {
    }

    /** @param flightId the supplier's segment id; @param journeyCode {@code origin/destination} of its journey */
    record MealOffer(String flightId, String code, String name, String description, String amount, double actualAmount,
                     int available, String origin, String destination, String departure, String arrival,
                     String departureTerminal, String arrivalTerminal, String flightNumber, String journeyCode) {
    }

    /** @param passengers by the supplier's passenger key */
    record SeatMap(String offerId, String responseId, Map<String, SeatPassenger> passengers,
                   List<SeatSegment> segments) {
    }

    /** @param seatsBySegment the seat codes the passenger may take, by segment id */
    record SeatPassenger(String documentNumber, Map<String, Set<String>> seatsBySegment) {
    }

    /** @param carrier the operating carrier; @param flightNumber the operating number, else the marketing one */
    record SeatSegment(String segmentId, String origin, String destination, String departure, String arrival,
                       String departureTerminal, String arrivalTerminal, String flightTime, String carrier,
                       String flightNumber, String equipment, List<SeatDeck> decks) {
    }

    record SeatDeck(String name, List<SeatZone> zones) {
    }

    /** @param columns the column labels from left to right, null for an aisle; @param rows by row number */
    record SeatZone(String zoneId, String cabinClass, List<String> columns, List<SeatRow> rows) {
    }

    /** @param seats by column label; aisles and lavatories are left out */
    record SeatRow(int number, Map<String, SeatCell> seats) {
    }

    /**
     * @param prices    by the supplier's passenger key, agency currency; empty for an occupied or blocked seat
     * @param flatPrice the price when the supplier gave no price per passenger, else null
     */
    record SeatCell(String cellId, String code, String availability, List<String> characteristics,
                    Map<String, Double> prices, Double flatPrice) {
    }
}
