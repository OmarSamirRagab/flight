package com.odeysys.common.flight.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * One priced flight offer from one supplier account, in the agency currency. Replaces the legacy 95-field
 * {@code FlightOption}: what every supplier has is typed here, what only the supplier needs to continue (its offer
 * and response ids) is in {@link SupplierOfferState} and never leaves the server.
 *
 * @param supplierName   {@code TT_TS_SUPPLIER.SUPPLIER_NAME} (legacy {@code serviceVendor})
 * @param supplierType   {@code TT_TS_SUPPLIER.SUPPLIER_TYPE}
 * @param refundableInfo the credential's {@code display_name} (legacy {@code FlightFare.refundableInfo})
 * @param paxFares       one per passenger type searched, amounts for all passengers of that type
 * @param lcc            legacy {@code FlightOption.isLCCFlight}: not from a GDS (decides de-duplication)
 */
public record FlightOffer(
        String supplierName,
        Integer supplierType,
        int credentialId,
        String refundableInfo,
        List<Journey> journeys,
        List<PaxFare> paxFares,
        Price price,
        Penalty changeFee,
        Penalty cancelFee,
        boolean multiCarrier,
        boolean lcc,
        SupplierOfferState state) {

    public FlightOffer {
        journeys = List.copyOf(journeys);
        paxFares = List.copyOf(paxFares);
    }

    /**
     * @param cabinClass     cabin name of the journey (legacy {@code FlightFare.cabinClass})
     * @param platingCarrier legacy took the operating carrier of the journey's last segment
     */
    public record Journey(String origin, String destination, int numberOfStops, String cabinClass,
                          String platingCarrier, List<Segment> segments, JourneyFare fare) {
        public Journey {
            segments = List.copyOf(segments);
        }
    }

    public record Segment(String origin, String destination, LocalDateTime departure, LocalDateTime arrival,
                          String departureTerminal, String arrivalTerminal, int flightMinutes,
                          String marketingCarrier, String marketingFlightNumber,
                          String operatingCarrier, String operatingFlightNumber, String equipment,
                          SegmentFare fare) {
    }

    /**
     * Fare facts of one segment. @param serviceClass the segment's price class name, or its cabin code when the
     * supplier sent no price class (legacy {@code FlightLegs.classOfService})
     */
    public record SegmentFare(String cabinCode, String rbd, String serviceClass) {
    }

    /**
     * Fare facts legacy kept once per journey: brand of its last segment, the highest fare type over its segments,
     * the rules and penalties text of all its segments, and the baggage of each passenger type.
     */
    public record JourneyFare(String priceClassName, String fareType, List<String> rulesAndPenalties,
                              List<Baggage> baggage) {
        public JourneyFare {
            rulesAndPenalties = rulesAndPenalties == null ? null : List.copyOf(rulesAndPenalties);
            baggage = List.copyOf(baggage);
        }

        public Baggage baggageOf(PaxType type) {
            return baggage.stream().filter(b -> b.paxType() == type).findFirst()
                    .orElse(new Baggage(type, null, null));
        }
    }

    public record Baggage(PaxType paxType, String checkIn, String carryOn) {
    }

    /** Amounts for all {@code count} passengers of the type, agency currency. */
    public record PaxFare(PaxType type, int count, BigDecimal base, BigDecimal taxes) {
    }

    /**
     * Offer totals in the agency {@code currency}; {@code supplierTotal} is what the supplier quoted in
     * {@code supplierCurrency}, {@code rate} the exchange rate applied.
     */
    public record Price(BigDecimal base, BigDecimal taxes, BigDecimal total, String currency,
                       BigDecimal supplierTotal, String supplierCurrency, BigDecimal rate) {
    }

    /**
     * A change or cancel fee. {@code percent} fees have no currency; legacy kept them as text and re-parsed them.
     */
    public record Penalty(BigDecimal amount, boolean percent, String currency) {
    }
}
