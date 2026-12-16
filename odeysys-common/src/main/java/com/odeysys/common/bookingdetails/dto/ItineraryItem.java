package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.List;

/**
 * One element of {@code itineraryDataList}: the legacy {@code BookingDetailsItineraryDto}, one per flight booking.
 * {@code autoReissueHistory} is the only property legacy does not rename, so it comes first.
 */
@JsonPropertyOrder({"autoReissueHistory", "flightBookingDetails", "refundDetails", "passengerList",
        "flightJourneyList", "actionsDetails"})
public record ItineraryItem(
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<AutoReissueHistory> autoReissueHistory,
        @JsonProperty("flightBookingDetails") Flight flightBookingDetails,
        @JsonProperty("refundDetails") List<Refund> refundDetails,
        @JsonProperty("passengerList") List<Passenger> passengerList,
        @JsonProperty("flightJourneyList") List<Journey> flightJourneyList,
        @JsonProperty("actionsDetails") @JsonInclude(JsonInclude.Include.NON_NULL) Actions actionsDetails) {

    /**
     * Legacy {@code BookingDetailsFlightDto} (JSON {@code flightBookingDetails}). The last five properties are
     * getter-only in legacy (capital-B {@code BookingDate} and primitive {@code isXxx} booleans), so they come last.
     */
    @JsonPropertyOrder({"flightId", "orderId", "bookingRefNo", "tripType", "travelDate", "currency", "noOfPassenger",
            "bookingType", "bookingStatus", "origin", "destination", "sector", "airlinePNR", "gdsPNR",
            "paymentStatus", "lockedBy", "lastLockAcquirerUserType", "lockedStatus", "lockAcquiredReleasedDate",
            "agentBookingStatus", "invoiceNumber", "supplierName", "ticketPccId", "lockHolderName",
            "bookingTypeValue", "importBookedCase", "transactionId", "isContentEditable", "supplierPaymentMode",
            "warnings", "bookingDate", "payAfterHoldBooking", "ticketVoidAllowed", "cancelBookAndHoldAllowed",
            "partialRefundAllowed"})
    public record Flight(
            Integer flightId,
            String orderId,
            String bookingRefNo,
            int tripType,
            Date travelDate,
            String currency,
            int noOfPassenger,
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer bookingType,
            int bookingStatus,
            String origin,
            String destination,
            String sector,
            @JsonProperty("airlinePNR") String airlinePNR,
            @JsonProperty("gdsPNR") String gdsPNR,
            int paymentStatus,
            int lockedBy,
            String lastLockAcquirerUserType,
            int lockedStatus,
            Date lockAcquiredReleasedDate,
            int agentBookingStatus,
            String invoiceNumber,
            String supplierName,
            int ticketPccId,
            String lockHolderName,
            int bookingTypeValue,
            boolean importBookedCase,
            String transactionId,
            @JsonProperty("isContentEditable") Integer isContentEditable,
            @JsonInclude(JsonInclude.Include.NON_NULL) String supplierPaymentMode,
            List<Warning> warnings,
            Date bookingDate,
            boolean payAfterHoldBooking,
            boolean ticketVoidAllowed,
            boolean cancelBookAndHoldAllowed,
            boolean partialRefundAllowed) {}

    /** Legacy {@code WarningObject}. Title and message may hold {@code [[name:args]]} tokens. */
    public record Warning(String title, String message, WarningType type, int autoDismissMs,
            boolean showCloseButton) {}

    /** Legacy {@code WarningType}: written in lower case. */
    public enum WarningType {
        INFO, WARNING, SUCCESS, ERROR;

        @JsonValue
        public String value() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Legacy {@code BookingDetailsRefundDto}. */
    public record Refund(
            String refundId,
            Integer status,
            String remarks,
            Double cancelledAmount,
            Double cancellationCharge,
            Double refundAmount,
            List<RefundPassenger> passengers) {}

    /** Legacy {@code BookingDetailsRefundPassengerDto}; the amounts are only set for a partial refund. */
    public record RefundPassenger(Integer passengerNo, String name, String initials, Double refundAmount,
            Double cancellationCharge) {}

    /** Legacy {@code BookingDetailsPassengerDto}; primitive {@code isLeadPassenger} is written as {@code leadPassenger}, last. */
    @JsonPropertyOrder({"title", "firstName", "lastName", "age", "travellerId", "corporateId", "assignedTo", "emailId",
            "nationality", "mobileNo", "ticketNo", "passportExpiryDate", "passportNo", "bookingRefNo", "middleName",
            "dob", "gender", "phoneCode", "lastUpdatedBy", "passengerType", "bookingStatus", "passengerNo",
            "identityType", "refundStatus", "cancellationCharge", "passengerPrice", "voidAllowed", "refundAllowed",
            "autoRefundAllowed", "leadPassenger"})
    public record Passenger(
            int title,
            String firstName,
            String lastName,
            int age,
            long travellerId,
            long corporateId,
            Integer assignedTo,
            String emailId,
            String nationality,
            String mobileNo,
            String ticketNo,
            String passportExpiryDate,
            String passportNo,
            String bookingRefNo,
            String middleName,
            String dob,
            int gender,
            String phoneCode,
            long lastUpdatedBy,
            int passengerType,
            int bookingStatus,
            int passengerNo,
            String identityType,
            Integer refundStatus,
            Double cancellationCharge,
            Double passengerPrice,
            boolean voidAllowed,
            boolean refundAllowed,
            boolean autoRefundAllowed,
            boolean leadPassenger) {

        /** This passenger with the given action flags. */
        public Passenger withActions(boolean mayVoid, boolean mayRefund, boolean mayAutoRefund) {
            return new Passenger(title, firstName, lastName, age, travellerId, corporateId, assignedTo, emailId,
                    nationality, mobileNo, ticketNo, passportExpiryDate, passportNo, bookingRefNo, middleName, dob,
                    gender, phoneCode, lastUpdatedBy, passengerType, bookingStatus, passengerNo, identityType,
                    refundStatus, cancellationCharge, passengerPrice, mayVoid, mayRefund, mayAutoRefund,
                    leadPassenger);
        }

        /** This passenger with the given refund status and cancellation charge. */
        public Passenger withRefund(Integer newRefundStatus, Double newCancellationCharge) {
            return new Passenger(title, firstName, lastName, age, travellerId, corporateId, assignedTo, emailId,
                    nationality, mobileNo, ticketNo, passportExpiryDate, passportNo, bookingRefNo, middleName, dob,
                    gender, phoneCode, lastUpdatedBy, passengerType, bookingStatus, passengerNo, identityType,
                    newRefundStatus, newCancellationCharge, passengerPrice, voidAllowed, refundAllowed,
                    autoRefundAllowed, leadPassenger);
        }
    }

    /**
     * Legacy {@code BookingDetailsJourneyDto}. {@code sector} is always derived from origin and destination, as the
     * legacy hand-written getter does.
     */
    @JsonPropertyOrder({"origin", "destination", "sector", "bookingClass", "cabinClass",
            "includeCheckInBaggageAllowance", "travelDate", "bundleServices", "isReleased", "flightSegmentList"})
    public record Journey(
            String origin,
            String destination,
            String sector,
            String bookingClass,
            Integer cabinClass,
            String includeCheckInBaggageAllowance,
            Date travelDate,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> bundleServices,
            @JsonProperty("isReleased") boolean released,
            @JsonProperty("flightSegmentList") List<Segment> flightSegmentList) {

        public Journey {
            sector = origin == null || destination == null ? "" : origin + " To " + destination;
        }
    }

    /**
     * Legacy {@code BookingDetailsFlightSegmentDto}. {@code arrivalDate} and {@code departureDate} are derived from
     * the date and time strings, as the legacy getters do; use {@link #of} to build one.
     */
    public record Segment(
            int segmentRefNo,
            int legOrder,
            String operatingCarrier,
            String origin,
            String destination,
            String sector,
            int noOfStops,
            String arrDate,
            String departureTerminal,
            String flightDuration,
            String deptDate,
            String deptTime,
            String arrivalTerminal,
            String bookingClass,
            String cabinClass,
            String arrTime,
            Date arrivalDate,
            Date departureDate) {

        /** One-digit fields allowed, as legacy SimpleDateFormat. */
        private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu-M-d H:m:s");

        @SuppressWarnings("java:S107")
        public static Segment of(int segmentRefNo, int legOrder, String operatingCarrier, String origin,
                String destination, String sector, int noOfStops, String arrDate, String departureTerminal,
                String flightDuration, String deptDate, String deptTime, String arrivalTerminal, String bookingClass,
                String cabinClass, String arrTime) {
            return new Segment(segmentRefNo, legOrder, operatingCarrier, origin, destination, sector, noOfStops,
                    arrDate, departureTerminal, flightDuration, deptDate, deptTime, arrivalTerminal, bookingClass,
                    cabinClass, arrTime, parseDateTime(arrDate, arrTime), parseDateTime(deptDate, deptTime));
        }

        /**
         * Legacy {@code parseDateTime}: a missing time is midnight, {@code HH} gets {@code :00:00}, {@code HH:mm}
         * gets {@code :00}; read in the server's time zone; anything unreadable is {@code null}.
         */
        static Date parseDateTime(String date, String time) {
            if (date == null) {
                return null;
            }
            String t = time == null || time.isEmpty() ? "00:00:00" : time;
            long colons = t.chars().filter(c -> c == ':').count();
            if (colons == 0) {
                t = t + ":00:00";
            } else if (colons == 1) {
                t = t + ":00";
            }
            try {
                LocalDateTime local = LocalDateTime.parse(date.trim() + " " + t.trim(), DATE_TIME);
                return Date.from(local.atZone(ZoneId.systemDefault()).toInstant());
            } catch (DateTimeParseException e) {
                return null;
            }
        }
    }

    /** Legacy {@code BookingDetailsActionsDto}; the boxed {@code isVoid*} flags keep their {@code is} prefix. */
    @JsonPropertyOrder({"showViewTicket", "canManualReissue", "canAutoReissue", "showSyncPnr", "showPayAndBook",
            "showModifiedTicket", "showCancelBtn", "showCancelHoldBtn", "showRefundBtn", "canReleaseLock",
            "showAutoRefundBtn", "showRefundDetailBtn", "canPayAndBook", "isVoidVisible", "isVoidDisabled",
            "showReleasePnrBtn"})
    public record Actions(
            boolean showViewTicket,
            boolean canManualReissue,
            boolean canAutoReissue,
            boolean showSyncPnr,
            boolean showPayAndBook,
            boolean showModifiedTicket,
            boolean showCancelBtn,
            boolean showCancelHoldBtn,
            boolean showRefundBtn,
            boolean canReleaseLock,
            boolean showAutoRefundBtn,
            boolean showRefundDetailBtn,
            boolean canPayAndBook,
            @JsonProperty("isVoidVisible") Boolean isVoidVisible,
            @JsonProperty("isVoidDisabled") Boolean isVoidDisabled,
            boolean showReleasePnrBtn) {}

    /** Legacy {@code AutoReissueHistoryDto}. */
    public record AutoReissueHistory(
            String bookingRef,
            String orderId,
            Integer bookingStatus,
            Date bookingDate,
            String action,
            boolean current,
            String leadPassenger,
            String origin,
            String destination,
            String ticketNumber,
            Float totalSales) {}
}
