package com.odeysys.portal.flight.dto;

import java.util.Map;

public record SearchResponse(OffersResponse searchOffers, Map<String, Object> groupedOffers,
                             Map<String, Map<String, AirlineOffers>> bestPriceOffers, SearchContext context,
                             boolean roundUpStatus) {
}
