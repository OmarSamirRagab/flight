package com.odeysys.portal.flight.dto;

import java.util.Map;

/** Legacy {@code FlightSearchResponseDto}; {@code tripType} is the label ({@code OneWay}, ...). */
public record OffersResponse(Map<String, SegmentType> segments, Map<String, JourneyType> journeys,
                             Map<String, PriceClassType> priceClasses,
                             Map<String, BaggageDetailsType> baggageDetails, Map<String, OfferType> offers,
                             String tripType) {
}
