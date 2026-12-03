package com.odeysys.portal.quote.dto;

import java.util.List;

/** Legacy {@code SearchMyQuotesRequestDTO}; dates {@code dd/MM/yyyy}, dateType 0 = creation date, else travel date. */
public record QuoteSearch(String quotesNo, String name, String companyName, String email, Integer dateType,
                          String fromDate, String toDate, List<String> quoteStatusValue) {
}
