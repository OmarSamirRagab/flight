package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One quote of the admin quotation report (legacy {@code SearchQuotationReportResponseDTO}).
 *
 * @param creationDate legacy {@code Timestamp.toString()} ("2026-12-17 10:20:30.0"), "" when unknown
 * @param travelDate   the same, at midnight
 * @param agentName    the agency's name
 * @param productType  always 0 (flight)
 * @param tripType     of a flight quote's search, "" otherwise
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"quotesNo", "clientName", "companyName", "mobileNo", "emailId", "creationDate", "travelDate",
        "agentName", "status", "productType", "tripType"})
public record QuotationReportRow(String quotesNo, String clientName, String companyName, String mobileNo, String emailId,
                                 String creationDate, String travelDate, String agentName, Integer status,
                                 Integer productType, String tripType) {
}
