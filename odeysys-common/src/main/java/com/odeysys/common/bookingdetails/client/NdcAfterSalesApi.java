package com.odeysys.common.bookingdetails.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * JSON of the NDC integration service: {@code /api/FlightBooking/Void}, {@code /api/v2/FlightBooking/Retrieve},
 * {@code /api/v2/refund/quota} and {@code /api/v2/refund}. Field order and nulls as legacy wrote them.
 */
final class NdcAfterSalesApi {

    private NdcAfterSalesApi() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Ticket(String ticketStatus, String ticketNumber, String carrierCode) {}

    record VoidRequest(String supplier, String credentialsSelector, String pnr, String gdsPnr, String bookingToken,
                       List<Ticket> voidTickets, String surName) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record VoidResponse(Boolean voided, List<Ticket> voidedTickets) {}

    record RetrieveRequest(String supplier, String credentialsSelector, String pnr, String gdsPNR,
                           String bookingToken) {}

    /** @param tickets by the supplier's passenger id */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record RetrieveResponse(Map<String, Ticket> tickets) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Money(BigDecimal amount, @JsonAlias("currencyCode") String currency) {}

    record Target(String paxId, @JsonInclude(JsonInclude.Include.NON_EMPTY) String ticketNumber) {}

    /** No targets: the whole order. */
    record QuoteRequest(String supplier, String credentialsSelector, String pnr, String gdsPNR, String bookingToken,
                        @JsonInclude(JsonInclude.Include.NON_EMPTY) String surName, List<Target> refundTargets) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Penalty(Money amount) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Message(String message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TargetResult(String paxId, String ticketNumber, Money totalRefund, Money totalBaseAmount,
                        Money totalRefundableTax, Money totalNonRefundableTax, List<Penalty> penalties) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record QuoteResponse(@JsonProperty("isRefundable") boolean refundable, Money totalRefund, Money totalBaseAmount,
                         Money totalRefundableTax, Money totalNonRefundableTax, List<Penalty> penalties,
                         List<TargetResult> refundTargets, String refundToken, String quoteExpiresAt,
                         List<Message> messages) {}

    record RefundRequest(String supplier, String credentialsSelector, String pnr, String gdsPNR, String refundToken,
                         Money expectedRefundAmount) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RefundResponse(String cancellationStatus, List<Message> messages) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Error(@JsonAlias("ErrorCode") String errorCode, @JsonAlias("ErrorMessage") String errorMessage,
                 @JsonAlias("Context") List<Context> context) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Context(String name, String value) {}
}
