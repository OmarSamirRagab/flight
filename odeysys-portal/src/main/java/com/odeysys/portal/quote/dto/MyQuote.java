package com.odeysys.portal.quote.dto;

import com.odeysys.common.flight.offer.OffersResponse;

import java.util.List;

/**
 * One saved quote of {@code POST /v2/booking/myQuotes} (legacy {@code SearchMyQuotesResponseDTO}).
 *
 * @param creationDate            legacy {@code Timestamp.toString()}, e.g. {@code 2026-08-05 13:59:18.0}; "" when none
 * @param travelDate              same format ({@code 2026-08-05 00:00:00.0}); "" when none
 * @param productType             always 0, as legacy
 * @param flightSearchResponseDto the saved flight options in the search response shape; empty when none can be read
 */
public record MyQuote(String quotesNo, String remarkStatus, String clientName, String companyName, String mobileNo,
                      String emailId, String creationDate, String travelDate, String agentName, Integer status,
                      Integer productType, String tripType, Double amount, String currency, String savedFrom,
                      long createdBy, List<OffersResponse> flightSearchResponseDto) {
}
