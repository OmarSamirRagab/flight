package com.odeysys.portal.booking.dto;

import com.odeysys.common.flight.offer.BaggageDetailsType;
import com.odeysys.common.flight.offer.JourneyType;
import com.odeysys.common.flight.offer.OfferType;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.offer.PriceClassType;
import com.odeysys.common.flight.offer.SegmentType;

import java.util.List;
import java.util.Map;

/**
 * Legacy {@code ImportPnrResponse}: the fields of a search result first, with the PNR as its only offer.
 *
 * @param token       header {@code token} of import-pnr-pricing and {@code FlightToken} of pay-import-pnr
 * @param ticketedPnr the supplier already ticketed it; the frontend does not let it be paid
 */
public record ImportPnrResponse(Map<String, SegmentType> segments, Map<String, JourneyType> journeys,
                                Map<String, PriceClassType> priceClasses,
                                Map<String, BaggageDetailsType> baggageDetails, Map<String, OfferType> offers,
                                String tripType, List<Passenger> passengerList, String token, boolean ticketedPnr) {

    public static ImportPnrResponse of(OffersResponse flight, List<Passenger> passengers, String token,
                                       boolean ticketedPnr) {
        return new ImportPnrResponse(flight.segments(), flight.journeys(), flight.priceClasses(),
                flight.baggageDetails(), flight.offers(), flight.tripType(), passengers, token, ticketedPnr);
    }

    /**
     * Legacy {@code importPnr.PassengerDto}.
     *
     * @param title             MR, MRS, MS, MISS, MSTR or INFANT; null when the PNR has another or none
     * @param passengerTypeCode ADT, CHD or INF
     */
    public record Passenger(String title, Name name, String birthDate, String passengerTypeCode, int age) {
    }

    /** Legacy {@code NameTypeDto}. */
    public record Name(String first, String middle, String last) {
    }
}
