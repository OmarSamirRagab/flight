package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.Date;
import java.util.List;

/**
 * Body of {@code GET /v2/bookingDetails2/itinerary/{orderId}}: the legacy {@code BookingDetailsResponseDto}.
 *
 * <p>Names, types and property order copy the legacy JSON (Jackson 2.15 defaults: nulls written, dates as epoch
 * millis, properties renamed with {@code @JsonProperty} moved to the end). The three lists hold one element per
 * flight booking of the order, in the same order.
 */
@JsonPropertyOrder({"clientInfo", "itineraryDataList", "costingPaymentList", "bookingInProgress", "passengerInfos",
        "agentOrder", "docsAndNotes"})
public record BookingDetailsResponse(
        ClientInfo clientInfo,
        List<ItineraryItem> itineraryDataList,
        List<CostingPayment> costingPaymentList,
        boolean bookingInProgress,
        List<PassengerInfo> passengerInfos,
        @JsonProperty("agentOrder") AgentOrder agentOrder,
        @JsonProperty("docsAndNotes") DocsAndNotes docsAndNotes) {

    /** Legacy {@code BookingDetailsClientInfo}. */
    public record ClientInfo(
            String firstName,
            String lastName,
            Integer customerType,
            String travelerId,
            String companyName,
            String emailId,
            String mobileNo,
            String address,
            String city,
            String nationality,
            String identityNo,
            String identityType) {}

    /**
     * Legacy {@code BookingDetailsAgentOrderDto} (JSON {@code agentOrder}). The legacy field
     * {@code lockAcquiredReleasedDate} is {@code @JsonIgnore} there, so it is not part of this record.
     */
    @JsonPropertyOrder({"createdByName", "lockHolderName", "orderId", "orderType", "lockedStatus",
            "lockDurationMinutes", "creationTime", "lastLockAquiredBy", "lastLockAcquirerUserType",
            "portalUserHasNotReleasedOrderLock", "agentBookStatus", "contentId", "orderCurrency", "branchId",
            "agencyId", "agencyPassCode", "docURL", "createdBy", "isContentEditable"})
    public record AgentOrder(
            String createdByName,
            String lockHolderName,
            String orderId,
            int orderType,
            int lockedStatus,
            Integer lockDurationMinutes,
            Date creationTime,
            int lastLockAquiredBy,
            String lastLockAcquirerUserType,
            boolean portalUserHasNotReleasedOrderLock,
            int agentBookStatus,
            Integer contentId,
            String orderCurrency,
            String branchId,
            String agencyId,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) String agencyPassCode,
            @JsonProperty("docURL") String docURL,
            Integer createdBy,
            @JsonProperty("isContentEditable") Integer isContentEditable) {}

    /** Legacy {@code BookingDetailsDispatchDocumentNotesDto} (JSON {@code docsAndNotes}). */
    @JsonPropertyOrder({"dispatchList", "documentList", "notesList", "issuedVoucherList"})
    public record DocsAndNotes(
            @JsonProperty("dispatchList") @JsonInclude(JsonInclude.Include.NON_NULL) List<Dispatch> dispatchList,
            @JsonProperty("documentList") List<Document> documentList,
            @JsonProperty("notesList") List<Note> notesList,
            @JsonProperty("issuedVoucherList") List<IssuedVoucher> issuedVoucherList) {}

    /** Legacy {@code BookingDetailsAgentOrderDispatchDto}; the portal never sends it. */
    public record Dispatch(
            Date creationTime,
            String deliveryModeVal,
            String recipientName,
            String cityName,
            String countryName,
            String stateName,
            Integer countryId,
            Integer stateId,
            Integer cityId,
            String address,
            Integer dispatchId,
            Integer deliveryMode,
            String emailId,
            String pinCode) {}

    /** Legacy {@code BookingDetailsAgentOrderDocumentDto}. */
    public record Document(Integer docSeq, String documentPath, String fileName, Date creationTime) {}

    /** Legacy {@code BookingDetailsAgentOrderNotesDto}. */
    public record Note(
            String bookingReferenceNo,
            Date creationTime,
            Integer operationType,
            String createdByName,
            Integer status,
            int agentBookingStatus,
            Integer noteId,
            String noteText,
            int productType,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean showDeleteBtn) {}

    /** Legacy {@code BookingDetailsIssuedVoucherDto}. */
    public record IssuedVoucher(
            String description,
            String travelDate,
            String bookingRefNo,
            String issuedOn,
            Integer bookingStatus,
            String invoiceNo) {}

    /** Legacy {@code BookingDetailsCostingAndPaymentDto}; {@code paymentInfo} is always absent on the portal. */
    @JsonPropertyOrder({"costingInfo", "paymentInfo"})
    public record CostingPayment(
            @JsonProperty("costingInfo") Costing costingInfo,
            @JsonProperty("paymentInfo") @JsonInclude(JsonInclude.Include.NON_NULL) Payment paymentInfo) {

        /** The element legacy writes when it has no costing for a booking: {@code {"costingInfo":null}}. */
        public static CostingPayment empty() {
            return new CostingPayment(null, null);
        }
    }

    /** Legacy {@code BookingDetailsCostingDto}. {@code totalProfitAmt} is always absent on the portal. */
    public record Costing(
            String bookingRefNo,
            String description,
            Date tripStartDate,
            int totalBookedCount,
            double totalSalesAmt,
            double totalNetAmt,
            @JsonInclude(JsonInclude.Include.NON_NULL) Double totalProfitAmt,
            double totalBookingAmt,
            double totalBookingNetAmt,
            double totalPaidBookingAmount,
            double totalUnpaidChargeAmount,
            double totalPaidChargeAmount,
            double totalUnpaidDiscountAmount,
            double totalPaidDiscountAmount,
            double bundleAmt,
            int bundleServiceCharge,
            List<PassengerCosting> passengerCostingList,
            double ssrAmt) {}

    /** Legacy {@code BookingDetailsPassengerCostingDto}. */
    public record PassengerCosting(
            String passengerInfo,
            Double netBaseFare,
            Double grossBaseFare,
            Double netTax,
            Double grossTax,
            Double totalAmount) {}

    /** Legacy {@code BookingDetailsPaymentDto} (admin only). */
    public record Payment(
            double totalOrderAmount,
            double totalPaidAmount,
            double totalRefundedAmount,
            double totalChargeAmount,
            double totalDiscountAmount,
            double totalPendingDiscountAmount,
            double totalPendingChargeAmount,
            double balance,
            double totalSalesAmt,
            double totalReceivedAmt,
            List<PaymentRow> receivedPaymentDetails) {}

    /** Legacy {@code BookingDetailsPaymentRowDto}. */
    public record PaymentRow(
            String invoiceNo,
            Date date,
            double amount,
            int paymentMode,
            String transactionId,
            int status,
            double manualMarkup,
            int invoiceType) {}
}
