package com.odeysys.common.bookingdetails.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only SQL of the booking-details page (legacy {@code BookingDetailsServiceImpl.getBookingDetails}): the order, its
 * flight bookings with their child rows, and the lookups legacy made through Hibernate. Child rows come in the order
 * legacy Hibernate gave them (its {@code @OrderBy} or the primary key); dates stay {@link Timestamp}, as Hibernate
 * gave them to legacy.
 */
@Repository
@RequiredArgsConstructor
public class BookingDetailsRepository {

    private final JdbcClient jdbc;

    /** {@code TT_TS_FLIGHT_BOOK} columns the page reads. */
    public record FlightBookRow(int id, String bookingRefNo, String orderId, String agencyId, String branchId,
            String origin, String destination, int tripType, int noOfPassenger, int bookingStatus, int bookingType,
            String currency, String holdTimeLimit, Timestamp creationTime, int createdBy, String supplierName,
            boolean pnrReleased, String flightDocUrl) {}

    /** {@code TT_TS_FB_SEGMENT_DETAIL}: one journey. */
    public record SegmentRow(int bookId, int segmentNo, String origin, String destination, Timestamp travelDate,
            String bookingClass, int cabinClass, String airlinePnr, String spPnr, String inclCheckInBaggage,
            int bookingStatus, int vendorType, String marketingCarrier, String operatingCarrier) {

        @SuppressWarnings("java:S107")
        public SegmentRow(int bookId, int segmentNo, String origin, String destination, Timestamp travelDate,
                          String bookingClass, int cabinClass, String airlinePnr, String spPnr,
                          String inclCheckInBaggage, int bookingStatus) {
            this(bookId, segmentNo, origin, destination, travelDate, bookingClass, cabinClass, airlinePnr, spPnr,
                    inclCheckInBaggage, bookingStatus, 0, null, null);
        }
    }

    /** {@code TT_TS_FB_FLIGHTS_LEG_DETAIL}: one flight of a journey. */
    public record LegRow(int bookId, int segmentRefNo, int legOrder, String origin, String destination,
            String deptDate, String arrDate, String deptTime, String arrTime, String airlineCode, String flightNo,
            String deptTerminal, String arrTerminal, String flightDuration, int noOfStops, String bookingClass,
            String operatingCarrier, String cabinClass) {}

    /** {@code TT_TS_FB_PASSENGER_DETAIL}. */
    public record PassengerRow(int bookId, String bookingRefNo, int passengerNo, Integer title, String firstName,
            String middleName, String lastName, int age, int gender, int passengerType, int leadPassenger,
            String mobileNo, String dob, String emailId, String passportNo, String passportExpiryDate,
            Integer identityType, String nationality, String associatedTo, int travellerId, int corporateId,
            int lastUpdatedBy, String phoneCode) {}

    /** {@code TT_TS_FB_PAX_SEG_BOOK_DETAIL}: a passenger on one journey, with the fare parts the costing reads. */
    public record PaxSegmentRow(int bookId, int segmentRefNo, int passengerNo, String ticketNo,
            int ticketBookingStatus, Double paxFare, String frequentFlyerNo, Fares fares) {

        public PaxSegmentRow(int bookId, int segmentRefNo, int passengerNo, String ticketNo, int ticketBookingStatus,
                             Double paxFare) {
            this(bookId, segmentRefNo, passengerNo, ticketNo, ticketBookingStatus, paxFare, null, Fares.NONE);
        }
    }

    /** {@code PAX_BASE_FARE}, {@code PAX_ODEYSYS_MARKUP}, ... of a pax segment; each may be null. */
    public record Fares(Double baseFare, Double markup, Double serviceCharge, Double discount, Double feeNTaxes,
            Double branchMarkup) {
        public static final Fares NONE = new Fares(null, null, null, null, null, null);
    }

    /** {@code TT_TS_FB_INVOICE_DETAIL}, with the agency markups the costing shares over the passengers. */
    public record InvoiceRow(int bookId, String invoiceNumber, int ticketingPccId, double agencyMarkup,
            double agencyOnflyMarkup, int branchMarkDownFlag, int searchPccId) {

        public InvoiceRow(int bookId, String invoiceNumber, int ticketingPccId) {
            this(bookId, invoiceNumber, ticketingPccId, 0, 0, 0, 0);
        }

        /** The credential the ticket was issued with, else the one it was searched with; 0 without one. */
        public int credentialId() {
            return Math.max(ticketingPccId > 0 ? ticketingPccId : searchPccId, 0);
        }
    }

    /**
     * {@code TT_TS_FB_PASSENGER_SSR}: an extra (0 baggage, 1 meal, 2 seat, 3 bundle, 4 bundle fare charge). The code
     * is the one of {@code TT_TS_FB_PASSENGER_SSR_CODE} when set, else the row's own (legacy {@code getSsrCode}).
     */
    public record SsrRow(int bookId, int passengerNo, int segmentRefNo, int legNo, int ssrNo, String ssrCode,
            int ssrType, double ssrAmount, String description, String currency) {}

    /** {@code TT_TS_FB_PASSENGER_SSR_EMD}. */
    public record EmdRow(int bookId, int passengerNo, int segmentRefNo, int legNo, int ssrNo, String emdTicketNumber,
            String connectedTicketNumber) {}

    /** An order charge ({@code TT_TS_AGENT_ORDER_CHARGE_DTLS}) or discount ({@code ..._DISCOUNT_DTLS}). */
    public record AmountRow(Double amount, int paymentStatus) {}

    /** {@code TT_TS_AGENT_ORDER_LOG_NOTES}. */
    public record NoteRow(int logSeq, Integer operationType, String noteText, Timestamp creationTime,
            Integer loggedBy, Timestamp lastModTime, Integer status, String bookingReferenceNo,
            int agentBookingStatus) {}

    /** {@code TT_TS_AGENT_ORDER_DOCUMENTS}. */
    public record DocumentRow(Integer docSeq, String documentPath, String fileName, Timestamp creationTime) {}

    /** {@code TT_TS_AGENT_ORDER}. */
    public record AgentOrderRow(int id, String orderId, String agencyId, String branchId, int orderType,
            String orderCurrency, Timestamp creationTime, int agentBookStatus, int lockedStatus,
            int lastLockAcquiredBy, Timestamp lastLockAcquiredDate) {}

    /** {@code TT_TS_AGENT_ORDER_CUSTOMER}. */
    public record CustomerRow(String firstName, String lastName, Integer customerType, String travelerId,
            String companyName, String emailId, String mobileNo, String address, String city, String country,
            String identityNo, Integer identityType) {}

    /** {@code TT_TS_AGENT_ORDER_PRODUCT_REF}: the lock and agent status of one booking. */
    public record ProductRefRow(String transactionId, int lockedStatus, int lockedReleasedBy,
            Timestamp lockAcquiredReleasedDate, int agentBookingStatus) {}

    /** {@code TT_TS_TRANSACTION}. */
    public record TransactionRow(String transactionId, int currentPaymentStatus) {}

    /** {@code CANCELLATION_DETAILS}: one passenger of a recorded refund. */
    public record CancellationRow(String refundId, int refundStatus, Double cancellationCharges, Double refundAmount,
            Double totalRefundAmount, Timestamp creationTime, String creditNoteNo, Integer passengerNo) {}

    /** The first {@code REFUND_DETAILS} row of a booking with its own cancellation rows. */
    public record RefundDetailsRow(String refundId, List<CancellationRow> cancellations) {}

    /** {@code AUTOMATIC_REFUND_REQUESTS}. */
    public record RefundRequestRow(int autoRefundId, String refundId, Boolean partialRefund,
            BigDecimal totalBookingAmount, BigDecimal totalCancellationAmount, BigDecimal totalRefundAmount,
            Integer status, Timestamp creationTime, String approvalRemarks) {}

    /** {@code AUTOMATIC_REFUND_REQUEST_PAX_DETAILS}. */
    public record RefundRequestPassengerRow(int autoRefundId, Integer passengerNo, BigDecimal cancellationChargeAmount,
            BigDecimal refundAmount) {}

    /** A passenger of a refund request with the request's status. */
    public record PassengerRequestStatus(Integer passengerNo, Integer status) {}

    /** {@code TT_TS_RULES}: the flight cancellation-charge rule. */
    public record CancellationRuleRow(Integer leviedBy, Double markupValue, Double markupValueChild,
            Double markupValueInfant) {}

    /** A row of procedure {@code GET_AUTO_REISSUE_BOOKING_HISTORY}. */
    public record ReissueHistoryRow(Timestamp bookingDate, String origin, String destination, String bookingRef,
            String orderId, Integer bookingStatus, Float amount, String firstName, String lastName,
            String ticketNumber) {}

    private static final String BOOK_IDS = "ID IN (:ids)";

    /** Legacy {@code FETCH_FLIGHT_BOOK_DETAIL_BY_ORDERID}: newest booking first. */
    public List<FlightBookRow> flightBooks(String orderId) {
        return jdbc.sql("""
                        SELECT ID, FB_BOOKING_REF_NO, ORDER_ID, AGENCY_ID, BRANCH_ID, ORIGIN, DESTINATION, TRIP_TYPE,
                               NO_OF_PASSENGER, BOOKING_STATUS, BOOKING_TYPE, CURRENCY, HOLD_TIME_LIMIT, CREATION_TIME,
                               CREATED_BY, SUPPLIER_NAME, IS_PNR_RELEASED, FLIGHT_DOC_URL
                        FROM TT_TS_FLIGHT_BOOK WHERE ORDER_ID = ? ORDER BY CREATION_TIME DESC, ID DESC""")
                .param(orderId)
                .query((rs, i) -> new FlightBookRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8), rs.getInt(9), rs.getInt(10),
                        rs.getInt(11), rs.getString(12), rs.getString(13), rs.getTimestamp(14), rs.getInt(15),
                        rs.getString(16), rs.getBoolean(17), rs.getString(18)))
                .list();
    }

    public List<SegmentRow> segments(Collection<Integer> bookIds) {
        return jdbc.sql("""
                        SELECT ID, SEGMENT_NO, ORIGIN, DESTINATION, TRAVEL_DATE, BOOKING_CLASS, CABIN_CLASS, AIRLINE_PNR,
                               SP_PNR, INCL_CHECKIN_BAG_ALLOWANCE, BOOKING_STATUS, VENDOR_TYPE,
                               MARKETING_CARRIER, OPERATING_CARRIER
                        FROM TT_TS_FB_SEGMENT_DETAIL WHERE\s""" + BOOK_IDS + " ORDER BY ID, SEGMENT_NO")
                .param("ids", bookIds)
                .query((rs, i) -> new SegmentRow(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5), rs.getString(6), rs.getInt(7), rs.getString(8), rs.getString(9),
                        rs.getString(10), rs.getInt(11), rs.getInt(12), rs.getString(13), rs.getString(14)))
                .list();
    }

    public List<LegRow> legs(Collection<Integer> bookIds) {
        return jdbc.sql("""
                        SELECT ID, SEGMENT_REF_NO, LEG_ORDER, ORIGIN, DESTINATION, DEPT_DATE, ARR_DATE, DEPT_TIME,
                               ARR_TIME, AIRLINE_CODE, FLIGHT_NO, DEPT_TERMINAL, ARRIVAL_TERMINAL, FLIGHT_DURATION,
                               NO_OF_STOPS, BOOKING_CLASS, OPERATING_CARRIER, CABIN_CLASS
                        FROM TT_TS_FB_FLIGHTS_LEG_DETAIL WHERE\s""" + BOOK_IDS
                        + " ORDER BY ID, SEGMENT_REF_NO, LEG_ORDER")
                .param("ids", bookIds)
                .query((rs, i) -> new LegRow(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13), rs.getString(14),
                        rs.getInt(15), rs.getString(16), rs.getString(17), rs.getString(18)))
                .list();
    }

    public List<PassengerRow> passengers(Collection<Integer> bookIds) {
        return jdbc.sql("""
                        SELECT ID, FB_BOOKING_REF_NO, PASSENGER_NO, TITLE, FIRST_NAME, MIDDLE_NAME, LAST_NAME, AGE,
                               GENDER, PASSENGER_TYPE, LEAD_PASSENGER, MOBILE_NO, DOB, EMAIL_ID, PASSPORT_NO,
                               PASSPORT_EXPIRY_DATE, IDENTITY_TYPE, NATIONALITY, ASSOICATED_TO, TRAVELER_ID,
                               CORPORATE_ID, LAST_UPDATED_BY, PHONE_CODE
                        FROM TT_TS_FB_PASSENGER_DETAIL WHERE\s""" + BOOK_IDS
                        + " ORDER BY ID, FB_BOOKING_REF_NO, PASSENGER_NO")
                .param("ids", bookIds)
                .query((rs, i) -> new PassengerRow(rs.getInt(1), rs.getString(2), rs.getInt(3),
                        nullableInt(rs, 4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8),
                        rs.getInt(9), rs.getInt(10), rs.getInt(11), rs.getString(12), rs.getString(13),
                        rs.getString(14), rs.getString(15), rs.getString(16), nullableInt(rs, 17), rs.getString(18),
                        rs.getString(19), rs.getInt(20), rs.getInt(21), rs.getInt(22), rs.getString(23)))
                .list();
    }

    public List<PaxSegmentRow> paxSegments(Collection<Integer> bookIds) {
        return jdbc.sql("""
                        SELECT ID, SEGMENT_REF_NO, PASSENGER_NO, TICKET_NO, TICKET_BOOKING_STATUS, PAX_ODEYSYS_FARE,
                               FREQUENT_FLYER_NO, PAX_BASE_FARE, PAX_ODEYSYS_MARKUP, PAX_ODEYSYS_SERVICE_CHARGE,
                               PAX_ODEYSYS_DISCOUNT, PAX_FEE_N_TAXES, TT_PAX_BRANCH_ONFLY_MARKUP
                        FROM TT_TS_FB_PAX_SEG_BOOK_DETAIL WHERE\s""" + BOOK_IDS
                        + " ORDER BY ID, FB_BOOKING_REF_NO, SEGMENT_REF_NO, PASSENGER_NO")
                .param("ids", bookIds)
                .query((rs, i) -> new PaxSegmentRow(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4),
                        rs.getInt(5), nullableDouble(rs, 6), rs.getString(7),
                        new Fares(nullableDouble(rs, 8), nullableDouble(rs, 9), nullableDouble(rs, 10),
                                nullableDouble(rs, 11), nullableDouble(rs, 12), nullableDouble(rs, 13))))
                .list();
    }

    public List<InvoiceRow> invoices(Collection<Integer> bookIds) {
        return jdbc.sql("""
                        SELECT ID, INVOICE_NUMBER, TICKETING_PCC_ID, ODEYSYS_AGENCY_MARKUP, ODEYSYS_AGENT_ONFLY_MARKUP,
                               TT_BRANCH_ONFLY_MARKDOWN, SEARCH_PCC_ID
                        FROM TT_TS_FB_INVOICE_DETAIL WHERE\s""" + BOOK_IDS + " ORDER BY ID, FB_BOOKING_REF_NO, VENDOR_SEQ")
                .param("ids", bookIds)
                .query((rs, i) -> new InvoiceRow(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getDouble(4),
                        rs.getDouble(5), rs.getInt(6), rs.getInt(7)))
                .list();
    }

    /** Every extra of the bookings, in the legacy primary-key order (ID, PASSENGER_NO, LEG_NO, SSR_NO). */
    public List<SsrRow> ssrs(Collection<Integer> bookIds) {
        return jdbc.sql("""
                        SELECT S.ID, S.PASSENGER_NO, S.SEGMENT_REF_NO, S.LEG_NO, S.SSR_NO,
                               COALESCE(NULLIF(C.SSR_CODE, ''), S.SSR_CODE), S.SSR_TYPE, S.SSR_AMOUNT, S.DESCRIPTION,
                               S.CURRENCY
                        FROM TT_TS_FB_PASSENGER_SSR S
                        LEFT JOIN TT_TS_FB_PASSENGER_SSR_CODE C ON C.FLIGHT_BOOK_ID = S.ID
                             AND C.PASSENGER_NO = S.PASSENGER_NO AND C.LEG_NO = S.LEG_NO AND C.SSR_NO = S.SSR_NO
                        WHERE S.ID IN (:ids) ORDER BY S.ID, S.PASSENGER_NO, S.LEG_NO, S.SSR_NO""")
                .param("ids", bookIds)
                .query((rs, i) -> new SsrRow(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                        rs.getString(6), rs.getInt(7), rs.getDouble(8), rs.getString(9), rs.getString(10)))
                .list();
    }

    public List<EmdRow> emds(Collection<Integer> bookIds) {
        return jdbc.sql("""
                        SELECT ID, PASSENGER_NO, SEGMENT_REF_NO, LEG_NO, SSR_NO, EMD_TICKET_NUMBER, CONNECTED_TICKET_NUMBER
                        FROM TT_TS_FB_PASSENGER_SSR_EMD WHERE\s""" + BOOK_IDS
                        + " ORDER BY ID, FB_BOOKING_REF_NO, PASSENGER_NO, EMD_NO")
                .param("ids", bookIds)
                .query((rs, i) -> new EmdRow(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                        rs.getString(6), rs.getString(7)))
                .list();
    }

    /** The order's charges on one booking. */
    public List<AmountRow> charges(int orderContentId, String bookingRefNo) {
        return amounts("SELECT CHARGE_AMOUNT, PAYMENT_STATUS FROM TT_TS_AGENT_ORDER_CHARGE_DTLS "
                + "WHERE ID = ? AND BOOKING_REF_NO = ? ORDER BY CHARGE_TXN_ID", orderContentId, bookingRefNo);
    }

    /** The order's discounts on one booking. */
    public List<AmountRow> discounts(int orderContentId, String bookingRefNo) {
        return amounts("SELECT DISCOUNTED_AMOUNT, PAYMENT_STATUS FROM TT_TS_AGENT_ORDER_DISCOUNT_DTLS "
                + "WHERE ID = ? AND BOOKING_REF_NO = ? ORDER BY DISCOUNT_TXN_ID", orderContentId, bookingRefNo);
    }

    private List<AmountRow> amounts(String sql, int orderContentId, String bookingRefNo) {
        return jdbc.sql(sql).param(orderContentId).param(bookingRefNo)
                .query((rs, i) -> new AmountRow(nullableDouble(rs, 1), rs.getInt(2)))
                .list();
    }

    /** The order's log notes in primary-key order. */
    public List<NoteRow> notes(int orderContentId) {
        return jdbc.sql("""
                        SELECT LOG_SEQ, OPERATION_TYPE, NOTE_TEXT, CREATION_TIME, LOGGED_BY, LAST_MOD_TIME, STATUS,
                               BOOKING_REFERENCE_NO, AGENT_BOOKING_STATUS
                        FROM TT_TS_AGENT_ORDER_LOG_NOTES WHERE ID = ? ORDER BY LOG_SEQ""")
                .param(orderContentId)
                .query((rs, i) -> new NoteRow(rs.getInt(1), nullableInt(rs, 2), rs.getString(3), rs.getTimestamp(4),
                        nullableInt(rs, 5), rs.getTimestamp(6), nullableInt(rs, 7), rs.getString(8), rs.getInt(9)))
                .list();
    }

    public List<DocumentRow> documents(int orderContentId) {
        return jdbc.sql("SELECT DOC_SEQ, DOCUMENT_PATH, FILE_NAME, CREATION_TIME FROM TT_TS_AGENT_ORDER_DOCUMENTS "
                        + "WHERE ID = ? ORDER BY DOC_SEQ")
                .param(orderContentId)
                .query((rs, i) -> new DocumentRow(nullableInt(rs, 1), rs.getString(2), rs.getString(3),
                        rs.getTimestamp(4)))
                .list();
    }

    /** {@code TT_TS_FB_BOOKED_IMPORTS.IMPORT_CASE} (ordinal, may be null) per flight booking that has a row. */
    public Map<Integer, Integer> importCases(Collection<Integer> bookIds) {
        Map<Integer, Integer> cases = new HashMap<>();
        jdbc.sql("SELECT FLIGHT_BOOK_ID, IMPORT_CASE FROM TT_TS_FB_BOOKED_IMPORTS WHERE FLIGHT_BOOK_ID IN (:ids)")
                .param("ids", bookIds)
                .query(rs -> {
                    cases.put(rs.getInt(1), nullableInt(rs, 2));
                });
        return cases;
    }

    /** Legacy {@code FETCH_ORDER_BY_ORDERID} (the first row). */
    public Optional<AgentOrderRow> agentOrder(String orderId) {
        return jdbc.sql("""
                        SELECT ID, ORDER_ID, AGENCY_ID, BRANCH_ID, ORDER_TYPE, ORDER_CURRENCY, CREATION_TIME,
                               AGENT_BOOKING_STATUS, LOCKED_STATUS, LAST_LOCK_ACQUIRED_BY, LAST_LOCK_ACQUIRED_DATE
                        FROM TT_TS_AGENT_ORDER WHERE ORDER_ID = ? ORDER BY ID LIMIT 1""")
                .param(orderId)
                .query((rs, i) -> new AgentOrderRow(rs.getInt(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getInt(5), rs.getString(6), rs.getTimestamp(7), rs.getInt(8),
                        rs.getInt(9), rs.getInt(10), rs.getTimestamp(11)))
                .optional();
    }

    /** The order's customer (legacy took the first of a hash set; the lowest sequence is taken here). */
    public Optional<CustomerRow> customer(int orderContentId) {
        return jdbc.sql("""
                        SELECT FIRST_NAME, LAST_NAME, CUSTOMER_TYPE, TRAVELER_ID, COMPANY_NAME, EMAIL_ID, MOBILE_NO,
                               ADDRESS, CITY, COUNTRY, IDENTITY_NO, IDENTITY_TYPE
                        FROM TT_TS_AGENT_ORDER_CUSTOMER WHERE ID = ? ORDER BY CUSTOMER_SEQ LIMIT 1""")
                .param(orderContentId)
                .query((rs, i) -> new CustomerRow(rs.getString(1), rs.getString(2), nullableInt(rs, 3),
                        rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
                        rs.getString(9), rs.getString(10), rs.getString(11), nullableInt(rs, 12)))
                .optional();
    }

    /** Legacy {@code FETCH_ORDER_BY_REFERENCENO} (the first row). */
    public Optional<ProductRefRow> productRef(String bookingRefNo) {
        return jdbc.sql("""
                        SELECT TRANSACTION_ID, LOCKED_STATUS, LOCKED_RELEASED_BY, LOCK_ACQUIRED_RELEASED_DATE,
                               AGENT_BOOKING_STATUS
                        FROM TT_TS_AGENT_ORDER_PRODUCT_REF WHERE BOOKING_REF_NO = ?
                        ORDER BY ID, SEQUENCE, PRODUCT_TYPE LIMIT 1""")
                .param(bookingRefNo)
                .query((rs, i) -> new ProductRefRow(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getTimestamp(4),
                        rs.getInt(5)))
                .optional();
    }

    /** Legacy {@code GET_ORDER_TRANSACTION_DETAILS}: newest first. */
    public List<TransactionRow> orderTransactions(String orderId) {
        return jdbc.sql("SELECT TRANSACTION_ID, CURRENT_PAYMENT_STATUS FROM TT_TS_TRANSACTION WHERE ORDER_ID = ? "
                        + "ORDER BY CREATION_TIME DESC, ID DESC")
                .param(orderId)
                .query((rs, i) -> new TransactionRow(rs.getString(1), rs.getInt(2)))
                .list();
    }

    /** Legacy {@code fetchPgModalByTrasactionID}: the payment status of the first transaction holding the booking. */
    public Optional<Integer> paymentStatusOfBooking(String bookingRefNo) {
        return jdbc.sql("""
                        SELECT T.CURRENT_PAYMENT_STATUS FROM TT_TS_TRANSACTION_DETAILS D
                        JOIN TT_TS_TRANSACTION T ON T.ID = D.ID
                        WHERE D.PRODUCT_BOOKING_REF = ? ORDER BY D.ID LIMIT 1""")
                .param(bookingRefNo)
                .query(Integer.class)
                .optional();
    }

    /** Legacy {@code ORG_NAME_FROM_ORG_ID}: the organization's group name. */
    public Optional<String> organizationName(String organizationId) {
        return jdbc.sql("""
                        SELECT A.GROUP_NAME FROM TT_USER_GROUP A, TT_ORGANIZATION B
                        WHERE B.ORGANIZATION_ID = ? AND A.GROUP_ID = B.GROUP_ID LIMIT 1""")
                .param(organizationId)
                .query(String.class)
                .optional();
    }

    /** Legacy {@code FETCH_COUNTRY_NAME}. */
    public Optional<String> countryName(String countryId) {
        return jdbc.sql("SELECT COUNTRY_NAME FROM TT_COUNTRY WHERE COUNTRY_ID = ? LIMIT 1")
                .param(countryId)
                .query(String.class)
                .optional();
    }

    /** Legacy {@code SEARCH_CITY} by id. */
    public Optional<String> cityName(int cityId) {
        return jdbc.sql("SELECT CITY_NAME FROM TT_CITY WHERE CITY_ID = ? LIMIT 1")
                .param(cityId)
                .query(String.class)
                .optional();
    }

    /** {@code TT_TS_PAX.ADDRESS} of a traveller profile. */
    public Optional<String> travellerAddress(int travellerId) {
        return jdbc.sql("SELECT ADDRESS FROM TT_TS_PAX WHERE ID = ?")
                .param(travellerId)
                .query(String.class)
                .optional();
    }

    /** Legacy {@code getCountryCodeMap}: country name per country code. */
    public Map<String, String> countryNamesByCode(Collection<String> codes) {
        Map<String, String> names = new HashMap<>();
        if (codes.isEmpty()) {
            return names;
        }
        jdbc.sql("SELECT COUNTRY_CODE, COUNTRY_NAME FROM TT_COUNTRY WHERE COUNTRY_CODE IN (:codes)")
                .param("codes", codes)
                .query(rs -> {
                    names.put(rs.getString(1), rs.getString(2));
                });
        return names;
    }

    // ---------------------------------------------------------------- refunds (legacy MyBookingService)

    private static final String CANCELLATION_COLUMNS = "REFUND_ID, REFUND_STATUS, CANCELLATION_CHARGES, REFUND_AMOUNT, "
            + "TOTAL_REFUND_AMOUNT, CREATION_TIME, CREDIT_NOTE_NO, PASSENGER_NO";

    private record RefundHead(int seqNo, String refundId) {}

    /** Legacy {@code getRefundDetails}: the booking's first {@code REFUND_DETAILS} row and its cancellations. */
    public Optional<RefundDetailsRow> refundDetails(String bookingRefNo) {
        return jdbc.sql("SELECT SEQ_NO, REFUND_ID FROM REFUND_DETAILS WHERE BOOKING_REF_NO = ? ORDER BY SEQ_NO LIMIT 1")
                .param(bookingRefNo)
                .query((rs, i) -> new RefundHead(rs.getInt(1), rs.getString(2)))
                .optional()
                .map(head -> new RefundDetailsRow(head.refundId(), jdbc.sql("SELECT " + CANCELLATION_COLUMNS
                                + " FROM CANCELLATION_DETAILS WHERE SEQ_NO = ? ORDER BY SEQ_NO, REFUND_ID, PASSENGER_NO")
                        .param(head.seqNo())
                        .query(BookingDetailsRepository::cancellation)
                        .list()));
    }

    /** Legacy {@code FETCH_CANCELLATION_BY_REFUNDID}. */
    public List<CancellationRow> cancellationsByRefundId(String refundId) {
        return jdbc.sql("SELECT " + CANCELLATION_COLUMNS
                        + " FROM CANCELLATION_DETAILS WHERE REFUND_ID = ? ORDER BY SEQ_NO, REFUND_ID, PASSENGER_NO")
                .param(refundId)
                .query(BookingDetailsRepository::cancellation)
                .list();
    }

    /** Legacy {@code GET_AUTOMATIC_REFUND_REQUEST_BY_BOOKING_REF}: newest first. */
    public List<RefundRequestRow> refundRequests(String bookingRefNo) {
        return jdbc.sql("""
                        SELECT AUTO_REFUND_ID, REFUND_ID, IS_PARTIAL_REFUND, TOTAL_BOOKING_AMOUNT,
                               TOTAL_CANCELLATION_AMOUNT, TOTAL_REFUND_AMOUNT, STATUS, CREATION_TIME, APPROVAL_REMARKS
                        FROM AUTOMATIC_REFUND_REQUESTS WHERE FB_BOOKING_REF_NO = ?
                        ORDER BY CREATION_TIME DESC, AUTO_REFUND_ID DESC""")
                .param(bookingRefNo)
                .query((rs, i) -> {
                    boolean partial = rs.getBoolean(3);
                    Boolean partialRefund = rs.wasNull() ? null : partial;
                    return new RefundRequestRow(rs.getInt(1), rs.getString(2), partialRefund, rs.getBigDecimal(4),
                            rs.getBigDecimal(5), rs.getBigDecimal(6), nullableInt(rs, 7), rs.getTimestamp(8),
                            rs.getString(9));
                })
                .list();
    }

    /** Legacy {@code GET_PASSENGER_REFUNDS_BY_REFUND_APPROVAL_ID} for several requests. */
    public List<RefundRequestPassengerRow> refundRequestPassengers(Collection<Integer> autoRefundIds) {
        if (autoRefundIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT PARENT_AUTO_REFUND_ID, PASSENGER_NO, CANCELLATION_CHARGE_AMOUNT, REFUND_AMOUNT
                        FROM AUTOMATIC_REFUND_REQUEST_PAX_DETAILS WHERE PARENT_AUTO_REFUND_ID IN (:ids) ORDER BY ID""")
                .param("ids", autoRefundIds)
                .query((rs, i) -> new RefundRequestPassengerRow(rs.getInt(1), nullableInt(rs, 2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4)))
                .list();
    }

    /** Legacy {@code GET_REFUND_REQUEST_PASSENGER_STATUSES_BY_BOOKING_REF}: newest request first. */
    public List<PassengerRequestStatus> refundRequestPassengerStatuses(String bookingRefNo) {
        return jdbc.sql("""
                        SELECT P.PASSENGER_NO, R.STATUS FROM AUTOMATIC_REFUND_REQUEST_PAX_DETAILS P
                        JOIN AUTOMATIC_REFUND_REQUESTS R ON R.AUTO_REFUND_ID = P.PARENT_AUTO_REFUND_ID
                        WHERE R.FB_BOOKING_REF_NO = ? ORDER BY R.CREATION_TIME DESC, R.AUTO_REFUND_ID DESC, P.ID""")
                .param(bookingRefNo)
                .query((rs, i) -> new PassengerRequestStatus(nullableInt(rs, 1), nullableInt(rs, 2)))
                .list();
    }

    /** Legacy {@code fetchCountryByBranchId}: the branch's {@code COUNTRY_ID}, 0 when missing or not a number. */
    public int branchCountryId(String branchId) {
        return jdbc.sql("SELECT COUNTRY_ID FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ? LIMIT 1")
                .param(branchId)
                .query((rs, i) -> rs.getString(1))
                .optional()
                .map(value -> {
                    try {
                        return Integer.parseInt(value.trim());
                    } catch (NumberFormatException | NullPointerException e) {
                        return 0;
                    }
                })
                .orElse(0);
    }

    /** Legacy {@code FETCH_CANCELLATION_CHARGE_FOR_FLIGHT}: the first active rule of the country. */
    public Optional<CancellationRuleRow> cancellationRule(int countryId) {
        return jdbc.sql("""
                        SELECT LEIVED_BY, MARKUP_VALUE, MARKUP_VALUE_CHILD, MARKUP_VALUE_INFANT FROM TT_TS_RULES
                        WHERE RULE_TYPE = 3 AND RULE_SUB_TYPE = 0 AND STATUS = 1 AND APPROVAL_STATUS = 1
                          AND DATE(NOW()) >= DATE(RULE_START_DATE) AND DATE(NOW()) <= DATE(RULE_END_DATE)
                          AND FIND_IN_SET(?, COUNTRY) > 0
                        ORDER BY RULES_UID LIMIT 1""")
                .param(String.valueOf(countryId))
                .query((rs, i) -> new CancellationRuleRow(nullableInt(rs, 1), nullableDouble(rs, 2),
                        nullableDouble(rs, 3), nullableDouble(rs, 4)))
                .optional();
    }

    /** Procedure {@code GET_AUTO_REISSUE_BOOKING_HISTORY}: the booking's auto-reissue chain, oldest first. */
    public List<ReissueHistoryRow> autoReissueHistory(String bookingRefNo) {
        return jdbc.sql("CALL GET_AUTO_REISSUE_BOOKING_HISTORY(?)")
                .param(bookingRefNo)
                .query((rs, i) -> {
                    float amount = rs.getFloat("amount");
                    Float total = rs.wasNull() ? null : amount;
                    return new ReissueHistoryRow(rs.getTimestamp("bookingDate"), rs.getString("origin"),
                            rs.getString("destination"), rs.getString("bookingRef"), rs.getString("orderId"),
                            nullableInt(rs, rs.findColumn("bookingStatus")), total, rs.getString("firstName"),
                            rs.getString("lastName"), rs.getString("ticketNumber"));
                })
                .list();
    }

    private static CancellationRow cancellation(ResultSet rs, int row) throws SQLException {
        return new CancellationRow(rs.getString(1), rs.getInt(2), nullableDouble(rs, 3), nullableDouble(rs, 4),
                nullableDouble(rs, 5), rs.getTimestamp(6), rs.getString(7), nullableInt(rs, 8));
    }

    private static Integer nullableInt(ResultSet rs, int column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Double nullableDouble(ResultSet rs, int column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
