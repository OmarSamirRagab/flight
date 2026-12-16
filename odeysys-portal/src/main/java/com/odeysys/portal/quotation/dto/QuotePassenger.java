package com.odeysys.portal.quotation.dto;

import java.util.Date;
import java.util.List;

/**
 * One passenger of a saved quote, as legacy {@code GET /v2/quotation/{quotationId}} wrote its request
 * {@code Passenger} (dates as epoch millis, nulls written). The extras are rebuilt from
 * {@code TT_TS_QUOTE_PASSENGER_SSR} in the legacy {@code FlightServiceQuoteDto} shape.
 *
 * @param passengerType 1 adult, 2 child, 3 infant, from the age today
 * @param title         legacy {@code TypeTitle} code (-1 when the stored title is unknown)
 */
public record QuotePassenger(Integer sequence, Integer passengerType, Integer title, Integer assignedTo, Name name,
                             boolean leadPassenger, Date dob, String email, Phone phone, Document document,
                             String nationality, String selectedPassengerId, String ticketNumber,
                             Object frequentFlyer, String passengerRefID, ServiceQuote flightServiceQuote) {

    public record Name(String firstName, String lastName) {
    }

    public record Phone(long number, String code) {
    }

    /** @param type 1 passport, 2 iqama, 3 national id */
    public record Document(Integer type, String id, Date expirationDate) {
    }

    public record ServiceQuote(ServiceQuoteData flightServiceQuote, String currency) {
    }

    public record ServiceQuoteData(Ancillaries ancillaries, Baggage baggage, Bundles bundles,
                                   List<Object> onwardSelectedSeats, List<Object> returnSelectedSeats) {
    }

    public record Ancillaries(List<RouteAncillary> onwardRoutes, List<RouteAncillary> returnRoutes) {
    }

    public record RouteAncillary(String route, Seat seat, Meal meal) {
    }

    public record Seat(int rowCount, int seatInRow, List<Row> rows) {
    }

    public record Row(int rowNumber, List<SeatInfo> seats) {
    }

    public record SeatInfo(String availabilityType, String seatNumber, double seatPrice, Object seatMetaData) {
    }

    public record Meal(List<MealOption> options) {
    }

    public record MealOption(String mealName, String mealDescription, double mealPrice, String mealCode,
                             String mealImageLink, Object mealMetaData) {
    }

    public record Baggage(BaggageDirection onwardJourney, BaggageDirection returnJourney) {
    }

    public record BaggageDirection(List<BaggageOption> options) {
    }

    public record BaggageOption(String description, double baggagePrice, Object baggageMetaData) {
    }

    public record Bundles(List<BundleDirection> onwardJourney, List<BundleDirection> returnJourney) {
    }

    public record BundleDirection(String origin, String destination, List<BundleOption> options) {
    }

    public record BundleOption(String bundleName, double adultTotalPrice, double childTotalPrice,
                               double infantTotalPrice, List<String> includedServices, BundleMetaData bundleMetaData) {
    }

    /** Legacy {@code BundleMetaData}: only code, name and route are filled from a saved quote. */
    public record BundleMetaData(double adultTotalPrice, double adultTotalTax, double adultFeePrice,
                                 double childTotalPrice, double childTotalTax, double childFeePrice,
                                 double infantTotalPrice, double infantTotalTax, double infantFeePrice,
                                 String bundleCode, String bundleName, String origin, String destination,
                                 List<String> includedServices, String flightId, long expiresAt, String signature) {
    }
}
