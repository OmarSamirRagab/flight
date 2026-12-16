package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * One element of {@code passengerInfos}: the legacy {@code PassengerInfoDto} built by {@code PassengerSSRUtil}, the
 * passengers of one booking with their extras (meals, baggage, seats, bundles).
 *
 * @param baggageMap kept in insertion order (legacy uses a {@code LinkedHashMap})
 */
public record PassengerInfo(
        String bookingRefNo,
        List<ConfirmPassenger> passengerInfoList,
        @JsonProperty("passengerSSrSummary") SsrSummary passengerSSrSummary,
        Map<String, List<BaggageInfo>> baggageMap) {

    /**
     * Legacy {@code BookingConfirmPassDto}. {@code isLeadPassenger} is a boxed Integer there, so it keeps its
     * prefix; the two renamed lists come last.
     */
    @JsonPropertyOrder({"passengerType", "title", "firstName", "lastName", "isLeadPassenger",
            "frequentlyFlyerNumber", "flightNoList", "passengerSSrList", "paxSegmentList"})
    public record ConfirmPassenger(
            int passengerType,
            Integer title,
            String firstName,
            String lastName,
            @JsonProperty("isLeadPassenger") Integer isLeadPassenger,
            String frequentlyFlyerNumber,
            List<String> flightNoList,
            @JsonProperty("passengerSSrList") List<Ssr> passengerSSrList,
            @JsonProperty("paxSegmentList") List<PaxSegment> paxSegmentList) {}

    /** Legacy {@code BookingConfirmPassSsrDto}. */
    public record Ssr(
            int ssrType,
            int passengerNo,
            String description,
            String ssrCode,
            Integer ssrNo,
            double ssrAmount,
            int refSegmentNo,
            int refLegNo,
            String flightNo,
            String journeyRef,
            String segmentRef,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<EmdInfo> emdInfo) {}

    /** Legacy {@code BookingConfirmPaxSegDto}. */
    public record PaxSegment(String ticketNo, int passengerNo, int segmentRefNo) {}

    /** Legacy {@code BookingConfirmPassSsrSummaryDto}. */
    public record SsrSummary(
            BigDecimal mealValue,
            BigDecimal baggageValue,
            BigDecimal seatValue,
            BigDecimal bundleValue,
            BigDecimal bundleFareChargesValue) {}

    /** Legacy {@code PassengerBaggageInfo}; primitive {@code isDeparture}/{@code isArrival} lose the prefix and come last. */
    @JsonPropertyOrder({"originDestination", "baggage", "emdInfo", "departure", "arrival"})
    public record BaggageInfo(
            String originDestination,
            String baggage,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<EmdInfo> emdInfo,
            boolean departure,
            boolean arrival) {}

    /** Legacy {@code EmDDataInfo}. */
    public record EmdInfo(String emdTicketNumber, String connectedTicketNumber) {}
}
