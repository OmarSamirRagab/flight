package com.odeysys.gds.galileo.importpnr;

import java.util.List;
import java.util.Map;

/**
 * One {@code AirPricingInfo} of a pricing answer, kept as Galileo wrote it: it is sent back unchanged when the fare is
 * stored on the PNR before ticketing.
 *
 * @param type        ADT, CNN or INF
 * @param age         the children it prices; 0 for adults
 * @param travelers   how many travelers it prices; its amounts are for one
 * @param accountCode the corporate code it was priced with, or null
 */
record PricedFare(String type, int age, int travelers, Map<String, String> attributes, List<FareInfo> fareInfos,
                  List<BookingInfo> bookings, String accountCode) {

    record FareInfo(Map<String, String> attributes, String brandId, String brandTier) {
    }

    /** One per flight, in itinerary order. */
    record BookingInfo(String bookingCode, String cabinClass, String fareInfoRef) {
    }

    /**
     * The chosen pricing.
     *
     * @param totalPrice for all travelers, with its currency
     */
    record Solution(String totalPrice, List<PricedFare> fares) {
    }
}
