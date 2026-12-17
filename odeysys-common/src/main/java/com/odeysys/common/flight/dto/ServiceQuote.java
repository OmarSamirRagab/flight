package com.odeysys.common.flight.dto;

import java.util.List;

/**
 * A passenger's extras as the frontend gets them ({@code ssr-quote}, {@code bundles}) and sends the chosen ones back in
 * {@code passengers[].flightServiceQuote} (legacy {@code FlightServiceQuoteDto} and {@code dto/ssr}). Property order and
 * {@code double} amounts as legacy. Every option has a signature: what comes back is only used after
 * {@code SelectedExtrasService} checked it.
 */
public record ServiceQuote(Data flightServiceQuote, String currency) {

    /** Legacy {@code ServiceQuoteData}. */
    public record Data(Ancillaries ancillaries, Baggage baggage, Bundles bundles,
                       List<SelectedSeat> onwardSelectedSeats, List<SelectedSeat> returnSelectedSeats) {
    }

    public record Ancillaries(List<Route> onwardRoutes, List<Route> returnRoutes) {
    }

    /** @param seat only the old LCC connectors filled it (always null here); NDC seats come from {@code seat-map} */
    public record Route(String route, Object seat, Meal meal) {
    }

    public record Meal(List<MealOption> options) {
    }

    public record MealOption(String mealName, String mealDescription, double mealPrice, String mealCode,
                             String mealImageLink, MealMeta mealMetaData) {
    }

    /**
     * @param mealCharge       amount in the agency currency, two decimals
     * @param actualMealCharge amount in the supplier currency
     * @param flightId         the supplier's segment id
     */
    public record MealMeta(String mealCode, String mealDescription, String mealCharge, String mealName,
                           Integer availableMeals, Integer soldMeals, Integer allocatedMeals, String mealImageLink,
                           String mealCategoryCode, String ssrCategory, String flightNumber, String arrivalDateTime,
                           String departureDateTime, String segmentCode, String journeyCode, String rph,
                           String arrivalTerminal, String departureAirport, String arrivalAirport,
                           String departureTerminal, double actualMealCharge, String flightId, long expiresAt,
                           String signature) {

        /** Another price; the signature is dropped. */
        public MealMeta withPrice(String newCharge, double newActualCharge) {
            return with(newCharge, newActualCharge, expiresAt);
        }

        public MealMeta withExpiry(long newExpiresAt) {
            return with(mealCharge, actualMealCharge, newExpiresAt);
        }

        private MealMeta with(String newCharge, double newActualCharge, long newExpiresAt) {
            return new MealMeta(mealCode, mealDescription, newCharge, mealName, availableMeals, soldMeals,
                    allocatedMeals, mealImageLink, mealCategoryCode, ssrCategory, flightNumber, arrivalDateTime,
                    departureDateTime, segmentCode, journeyCode, rph, arrivalTerminal, departureAirport,
                    arrivalAirport, departureTerminal, newActualCharge, flightId, newExpiresAt, null);
        }
    }

    public record Baggage(BaggageDirection onwardJourney, BaggageDirection returnJourney) {
    }

    public record BaggageDirection(List<BaggageOption> options) {
    }

    public record BaggageOption(String description, double baggagePrice, BaggageMeta baggageMetaData) {
    }

    /**
     * @param amount       amount in the agency currency, two decimals
     * @param actualAmount amount in the supplier currency
     * @param flightId     the supplier's segment id when {@code isBaggagePerSegment}, else its journey id
     */
    public record BaggageMeta(String serviceID, int logicalFlightID, String departureDate, String amount,
                              Boolean overrideAmount, Boolean commissionable, Boolean refundable, String chargeComment,
                              String ssrName, String ssrCode, String description, double actualAmount,
                              String physicalFlightId, String optionId, String serviceValue, String codeType,
                              int quantityAvailable, int ssrCategory, String origin, String destination,
                              Boolean isBaggagePerSegment, String flightId, long expiresAt, String signature) {

        /** Another price; the signature is dropped. */
        public BaggageMeta withPrice(String newAmount, double newActualAmount) {
            return with(newAmount, newActualAmount, expiresAt);
        }

        public BaggageMeta withExpiry(long newExpiresAt) {
            return with(amount, actualAmount, newExpiresAt);
        }

        private BaggageMeta with(String newAmount, double newActualAmount, long newExpiresAt) {
            return new BaggageMeta(serviceID, logicalFlightID, departureDate, newAmount, overrideAmount,
                    commissionable, refundable, chargeComment, ssrName, ssrCode, description, newActualAmount,
                    physicalFlightId, optionId, serviceValue, codeType, quantityAvailable, ssrCategory, origin,
                    destination, isBaggagePerSegment, flightId, newExpiresAt, null);
        }
    }

    public record Bundles(List<BundleDirection> onwardJourney, List<BundleDirection> returnJourney) {
    }

    public record BundleDirection(String origin, String destination, List<BundleOption> options) {
    }

    public record BundleOption(String bundleName, double adultTotalPrice, double childTotalPrice,
                               double infantTotalPrice, List<String> includedServices, BundleMeta bundleMetaData) {
    }

    /** Amounts for one passenger of the type, agency currency. @param flightId the supplier's journey id */
    public record BundleMeta(double adultTotalPrice, double adultTotalTax, double adultFeePrice, double childTotalPrice,
                             double childTotalTax, double childFeePrice, double infantTotalPrice, double infantTotalTax,
                             double infantFeePrice, String bundleCode, String bundleName, String origin,
                             String destination, List<String> includedServices, String flightId, long expiresAt,
                             String signature) {
    }

    /** @param segmentCode the segment id of the seat map; @param price agency currency */
    public record SelectedSeat(String cellId, String cellCode, double price, String segmentOrigin,
                               String segmentDestination, String segmentCode, String cellAvailability,
                               List<String> cellCharacteristics, String signature, String zoneId, long expiresAt) {

        /** Another price; the signature is dropped. */
        public SelectedSeat withPrice(double newPrice) {
            return new SelectedSeat(cellId, cellCode, newPrice, segmentOrigin, segmentDestination, segmentCode,
                    cellAvailability, cellCharacteristics, null, zoneId, expiresAt);
        }
    }
}
