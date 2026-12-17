package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One line of the daily sales report (legacy {@code DailySalesReportDto}): a passenger's sale, payment or refund.
 *
 * @param bookingTime yyyy-MM-dd HH:mm:ss
 * @param travelDate  yyyy-MM-dd HH:mm:ss of the first flight
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branch", "agencyName", "organizationCode", "bookingTime", "passengerType", "clientName",
        "ticketNumber", "gdsPnr", "airlinePnr", "status", "travelDate", "route", "segmentsCount", "supplier", "iataName",
        "netBasicFare", "grossBasicFare", "totalPayableToSupplier", "netTax", "discount", "profit", "total",
        "refundAmount", "refundCommission", "paymentType", "bookingRef", "orderId"})
public record DailySalesRow(String branch, String agencyName, String organizationCode, String bookingTime,
                            String passengerType, String clientName, String ticketNumber, String gdsPnr, String airlinePnr,
                            String status, String travelDate, String route, Integer segmentsCount, String supplier,
                            String iataName, Double netBasicFare, Double grossBasicFare, Double totalPayableToSupplier,
                            Double netTax, Double discount, Double profit, Double total, Double refundAmount,
                            Double refundCommission, String paymentType, String bookingRef, String orderId) {
}
