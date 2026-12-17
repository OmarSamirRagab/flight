package com.odeysys.portal.quotation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.odeysys.portal.booking.dto.FareConfirmationRequest;

/**
 * Body of {@code POST /v2/quotation/send-quotation-mail} (legacy {@code FlightQuotationRequestDTO}). Of
 * {@code flightSearchResponse} only the offer ids (keys of {@code offers}) and each offer's
 * {@code priceDetails.onFlyMarkupAmount} are read: the offers come from the server store. {@code searchCriteria} only
 * fed legacy's saved-quote widget and is not read.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SendQuoteRequest(FareConfirmationRequest flightSearchResponse, QuotationPax passenger) {
}
