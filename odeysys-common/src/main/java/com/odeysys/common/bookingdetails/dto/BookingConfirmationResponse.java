package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.BaggageInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.ConfirmPassenger;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.SsrSummary;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The e-ticket and the booking-confirmation page: legacy {@code BookingConfirmationDto}. The order is the one legacy
 * Jackson 2 wrote: plain fields, then the {@code is...} flags (named by their getter), then the renamed properties.
 *
 * @param paymentSurcharge the bank charge of the order's newest transaction
 * @param userInfo         the agency; the e-mail and phone are the logged-in agent's
 * @param bundleMap        bundle descriptions by "origin-destination"
 * @param invoiceInfo      null when the booking was cancelled, voided, ... or prices are hidden on the e-ticket
 */
public record BookingConfirmationResponse(
        Integer orderType,
        double paymentSurcharge,
        boolean paymentStatus,
        String holdMsg,
        UserInfo userInfo,
        Map<String, Set<String>> bundleMap,
        Map<String, List<BaggageInfo>> baggageMap,
        String termsAndConditions,
        String agentName,
        String agentId,
        String logoName,
        String logoPath,
        String errorMsg,
        Integer agencyLegalType,
        boolean bookingInProgress,
        boolean ancillariesRemovedByReissue,
        boolean flightDateChanged,
        boolean importPnr,
        FlightInfo flightInfo,
        InvoiceInfo invoiceInfo,
        List<JourneyInfo> journeyInfoList,
        @JsonProperty("passengerSSrSummary") SsrSummary passengerSSrSummary,
        Passengers passengerInfo) {

    /** Legacy {@code BookingConfirmUserInfoDto}. */
    public record UserInfo(String name, String email, String phone, String logoPath) {}

    /** Legacy {@code BookingConfirmFlightInfoDto}. */
    public record FlightInfo(
            String bookingDate,
            int bookingStatus,
            boolean hasFlightError,
            String supplierName,
            String bookingRefNo,
            int tripType,
            int emailNotification,
            double totalFeeNTaxes,
            String origin,
            String destination,
            String orderId,
            String gdsPnr,
            String airlinePnr) {}

    /** Legacy {@code BookingConfirmInvoiceDto}. */
    public record InvoiceInfo(
            String currency,
            BigDecimal serviceCharges,
            BigDecimal discountPrice,
            BigDecimal agencyInvoiceAmt,
            BigDecimal feeNTaxes,
            BigDecimal totalTax,
            BigDecimal totalFare,
            BigDecimal totalAmt) {}

    /** Legacy {@code BookingConfirmJourneyDto}; the two dates are its first and last flight's departure dates. */
    public record JourneyInfo(
            String originCity,
            String destinationCity,
            String origin,
            String destination,
            String inclCheckInBaggAllowance,
            String adultCabinBagAllowance,
            String childInclChkInBagAllowance,
            String childCabinBagAllowance,
            String infantInclChkInBagAllowance,
            String infantCabinBagAllowance,
            String departureDateValue,
            int vendorType,
            int segmentNo,
            String returnDateValue,
            List<FlightSegment> segmentList) {}

    /** Legacy {@code BookingConfirmSegDto}. */
    public record FlightSegment(
            String flightDuration,
            String airlineCode,
            String airlineName,
            String cabinClass,
            String flightNo,
            String operatingCarrier,
            Location origin,
            Location destination,
            String arrivalDateTime,
            String departureDateTime,
            String deptDate,
            String deptTerminal,
            String arrTerminal,
            int segmentRefNo,
            String flightSwitchingWaitingTime,
            String equipment) {}

    /** Legacy {@code LocationDetailsDto}. */
    public record Location(String airPortName, String airPortCode, String cityName) {}

    /** Legacy {@code BookingConfirmPassInfoDto}. */
    public record Passengers(int noOfAdults, int noOfChilds, int noOfInfants,
                             List<ConfirmPassenger> passengerInfoList) {}
}
