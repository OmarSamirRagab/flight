package com.odeysys.admin.quote.dto;

import com.odeysys.common.flight.offer.OffersResponse;

import java.util.List;

/**
 * One saved quote (legacy {@code SearchMyQuotesResponseDTO}).
 *
 * @param agencyId                0 for a quote of the branch itself
 * @param creationDate            as {@code 2026-08-05 13:59:18.0}, like {@code travelDate}; "" when there is none
 * @param productType             always 0, as legacy
 * @param flightSearchResponseDto the saved flight options in the search response shape; empty when none can be read
 */
public record MyQuote(int branchId, int agencyId, String remarkStatus, String quotesNo, String clientName, String companyName,
                      String mobileNo, String emailId, String creationDate, String travelDate, String agentName, Integer status,
                      int productType, String tripType, Double amount, String currency, String savedFrom, long createdBy,
                      List<OffersResponse> flightSearchResponseDto) {
}
