package com.odeysys.common.bookingdetails.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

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
            String bookingClass, int cabinClass, String airlinePnr, String spPnr, String inclCheckInBaggage) {}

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

    /** {@code TT_TS_FB_PAX_SEG_BOOK_DETAIL}: a passenger on one journey. */
    public record PaxSegmentRow(int bookId, int segmentRefNo, int passengerNo, String ticketNo,
            int ticketBookingStatus, Double paxFare) {}

    /** {@code TT_TS_FB_INVOICE_DETAIL}. */
    public record InvoiceRow(int bookId, String invoiceNumber, int ticketingPccId) {}

    /** A bundle ({@code SSR_TYPE} 3) of {@code TT_TS_FB_PASSENGER_SSR}. */
    public record BundleRow(int bookId, int segmentRefNo, String description) {}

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
                               SP_PNR, INCL_CHECKIN_BAG_ALLOWANCE
                        FROM TT_TS_FB_SEGMENT_DETAIL WHERE\s""" + BOOK_IDS + " ORDER BY ID, SEGMENT_NO")
                .param("ids", bookIds)
                .query((rs, i) -> new SegmentRow(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5), rs.getString(6), rs.getInt(7), rs.getString(8), rs.getString(9),
                        rs.getString(10)))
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
                        SELECT ID, SEGMENT_REF_NO, PASSENGER_NO, TICKET_NO, TICKET_BOOKING_STATUS, PAX_ODEYSYS_FARE
                        FROM TT_TS_FB_PAX_SEG_BOOK_DETAIL WHERE\s""" + BOOK_IDS
                        + " ORDER BY ID, FB_BOOKING_REF_NO, SEGMENT_REF_NO, PASSENGER_NO")
                .param("ids", bookIds)
                .query((rs, i) -> new PaxSegmentRow(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4),
                        rs.getInt(5), nullableDouble(rs, 6)))
                .list();
    }

    public List<InvoiceRow> invoices(Collection<Integer> bookIds) {
        return jdbc.sql("SELECT ID, INVOICE_NUMBER, TICKETING_PCC_ID FROM TT_TS_FB_INVOICE_DETAIL WHERE " + BOOK_IDS
                        + " ORDER BY ID, FB_BOOKING_REF_NO, VENDOR_SEQ")
                .param("ids", bookIds)
                .query((rs, i) -> new InvoiceRow(rs.getInt(1), rs.getString(2), rs.getInt(3)))
                .list();
    }

    public List<BundleRow> bundles(Collection<Integer> bookIds) {
        return jdbc.sql("SELECT ID, SEGMENT_REF_NO, DESCRIPTION FROM TT_TS_FB_PASSENGER_SSR WHERE SSR_TYPE = 3 AND "
                        + BOOK_IDS + " ORDER BY ID, FB_BOOKING_REF_NO, PASSENGER_NO, LEG_NO, SSR_NO")
                .param("ids", bookIds)
                .query((rs, i) -> new BundleRow(rs.getInt(1), rs.getInt(2), rs.getString(3)))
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

    /**
     * Text of the order's first log note, or empty without notes; a null text is read as "".
     */
    public Optional<String> firstNoteText(int orderContentId) {
        return jdbc.sql("SELECT COALESCE(NOTE_TEXT, '') FROM TT_TS_AGENT_ORDER_LOG_NOTES WHERE ID = ? "
                        + "ORDER BY LOG_SEQ LIMIT 1")
                .param(orderContentId)
                .query(String.class)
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

    private static Integer nullableInt(ResultSet rs, int column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Double nullableDouble(ResultSet rs, int column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
