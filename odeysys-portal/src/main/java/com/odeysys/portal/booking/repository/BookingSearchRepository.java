package com.odeysys.portal.booking.repository;

import com.odeysys.portal.booking.dto.SearchRequest;
import com.odeysys.portal.booking.dto.StatusOption;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * SQL of my bookings: the agency's flight orders (legacy {@code MyBookingDaoImpl}: same joins, filters and grouping)
 * and the pay-and-book checks. Every filter is a bound parameter.
 */
@Repository
@RequiredArgsConstructor
public class BookingSearchRepository {

    private final JdbcClient jdbc;

    /** One order of the search, before the pay-and-book flags. */
    public record OrderRow(String orderId, String client, String ref, Integer flightId, String bookedBy,
                           String orderDate, float total, int orderStatus, int bookingStatus, int vendorType,
                           String lastTicketing, String supplier) {
    }

    /** The first flight booking of an order. */
    public record FlightBookRow(int id, String supplier, String branchId, Integer tripType, String origin,
                                String destination) {
    }

    public record SegmentRow(String carrier, String origin, String destination) {
    }

    public List<StatusOption> findStatuses(String typeName) {
        return jdbc.sql("SELECT INT_CODE, VALUE FROM TT_ENUM_VALUES WHERE TYPE_NAME = ? ORDER BY INT_CODE")
                .param(typeName)
                .query((rs, i) -> new StatusOption(rs.getInt(1), rs.getString(2)))
                .list();
    }

    // ---------------------------------------------------------------- search

    private static final String JOINS = """
             FROM TT_TS_AGENT_ORDER aom
            INNER JOIN TT_TS_AGENT_ORDER_PRODUCT_REF aopr ON aom.ID = aopr.ID
            INNER JOIN TT_TS_AGENT_ORDER_CUSTOMER aocm ON aom.ID = aocm.ID
            INNER JOIN TT_TS_FLIGHT_BOOK fb ON aom.AGENCY_ID = fb.AGENCY_ID AND aom.ORDER_ID = fb.ORDER_ID
            INNER JOIN TT_TS_FB_SEGMENT_DETAIL fsd ON fb.ID = fsd.ID
            INNER JOIN TT_TS_FB_PAX_SEG_BOOK_DETAIL fsbd ON fb.ID = fsbd.ID
            INNER JOIN TT_TS_FB_INVOICE_DETAIL fidm ON fb.ID = fidm.ID
            INNER JOIN TT_USER um ON um.USER_ID = fb.LOGIN_ID
            WHERE aom.AGENCY_ID = ?""";

    /** The filters after {@code aom.AGENCY_ID = ?} and all their parameters (agency first). */
    private record Where(String sql, List<Object> params) {
    }

    private static Where where(String agencyCode, SearchRequest request, LocalDate from, LocalDate to) {
        StringBuilder where = new StringBuilder();
        List<Object> params = new ArrayList<>(List.of(agencyCode));
        boolean byAgencyStatus = request.agencyBookingStatus() != null;
        filter(where, params, request.bookingRef(),
                byAgencyStatus ? "aopr.BOOKING_REF_NO = ?" : "fb.FB_BOOKING_REF_NO = ?");
        filter(where, params, request.clientName(), "CONCAT(aocm.FIRST_NAME, ' ', aocm.LAST_NAME) = ?");
        filter(where, params, request.airlinePNR(), "fsd.AIRLINE_PNR = ?");
        filter(where, params, request.gdsPnr(), "fsd.SP_PNR = ?");
        filter(where, params, request.clientEmail(), "aocm.EMAIL_ID = ?");
        filter(where, params, request.paxFirstName(), "aocm.FIRST_NAME = ?");
        filter(where, params, request.paxLastName(), "aocm.LAST_NAME = ?");
        filter(where, params, request.invoiceNo(), "fidm.TRANSACTION_ID = ?");
        filter(where, params, request.customerProfileId(), "aocm.CUSTOMER_REF_ID = ?");
        filter(where, params, request.orderId(), "fb.ORDER_ID = ?");
        if (byAgencyStatus) {
            where.append(isBlank(request.bookingRef()) ? " AND aom.AGENT_BOOKING_STATUS = ?" : " AND aopr.AGENT_BOOKING_STATUS = ?");
            params.add(request.agencyBookingStatus());
        }
        filter(where, params, request.ticketNo(), "fsbd.TICKET_NO = ?");
        where.append(" AND fb.CREATION_TIME >= ? AND fb.CREATION_TIME < ?");
        params.add(from.atStartOfDay());
        params.add(to.plusDays(1).atStartOfDay());
        if (request.bookingStatus() != null) {
            where.append(" AND fb.BOOKING_STATUS = ?");
            params.add(request.bookingStatus());
        }
        if (!isBlank(request.travelDate())) {
            where.append(" AND DATE(fsd.TRAVEL_DATE) = ?");
            params.add(request.travelDate().trim());
        }
        return new Where(where.toString(), params);
    }

    private static void filter(StringBuilder where, List<Object> params, String value, String clause) {
        if (!isBlank(value)) {
            where.append(" AND ").append(clause);
            params.add(value.trim());
        }
    }

    /** Flight bookings of the agency created between {@code from} and {@code to} (inclusive) matching the request. */
    public Long countBookings(String agencyCode, SearchRequest request, LocalDate from, LocalDate to) {
        Where where = where(agencyCode, request, from, to);
        return jdbc.sql("SELECT COUNT(DISTINCT fb.ID)" + JOINS + where.sql()).params(where.params())
                .query(Long.class).single();
    }

    /** One page of the orders of {@link #countBookings}, newest first; {@code page}/{@code size} 0 = everything. */
    public List<OrderRow> findOrders(String agencyCode, SearchRequest request, LocalDate from, LocalDate to, int page,
                                     int size) {
        Where where = where(agencyCode, request, from, to);
        String sql = """
                SELECT aom.ORDER_ID, ANY_VALUE(CONCAT(aocm.FIRST_NAME, ' ', aocm.LAST_NAME)), fb.FB_BOOKING_REF_NO,
                       ANY_VALUE(fb.ID), ANY_VALUE(um.USER_ALIAS), DATE_FORMAT(aom.CREATION_TIME, '%Y-%m-%d'),
                       aom.ORDER_TOTAL, aom.ORDER_STATUS, ANY_VALUE(fb.BOOKING_STATUS), ANY_VALUE(fsd.VENDOR_TYPE),
                       ANY_VALUE(DATE_FORMAT(fb.LAST_TICKETING_DATE, '%Y-%m-%dT%H:%i:%s')), ANY_VALUE(fb.SUPPLIER_NAME)"""
                + JOINS + where.sql()
                + " GROUP BY aom.ID, aom.ORDER_ID, aom.ORDER_TYPE, aom.ORDER_STATUS, aom.CREATION_TIME, aom.ORDER_TOTAL,"
                + " fb.FB_BOOKING_REF_NO, aom.ORDER_CURRENCY, aocm.FIRST_NAME, aocm.LAST_NAME"
                + " ORDER BY aom.CREATION_TIME DESC";
        List<Object> pageParams = new ArrayList<>(where.params());
        if (page > 0 && size > 0) {
            sql += " LIMIT ?, ?";
            pageParams.add((page - 1) * size);
            pageParams.add(size);
        }
        return jdbc.sql(sql).params(pageParams)
                .query((rs, i) -> new OrderRow(rs.getString(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6), rs.getFloat(7),
                        rs.getInt(8), rs.getInt(9), rs.getInt(10), rs.getString(11), rs.getString(12)))
                .list();
    }

    // ---------------------------------------------------------------- pay and book

    public Integer countPendingTransfers(String bookingRef) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE FB_BOOKING_REF_NO = ? AND TRANSFER_PNR_REQUEST_STATUS = 0""")
                .param(bookingRef).query(Integer.class).single();
    }

    public Optional<FlightBookRow> findFirstFlightBook(String orderId, String agencyCode) {
        return jdbc.sql("""
                        SELECT ID, SUPPLIER_NAME, BRANCH_ID, TRIP_TYPE, ORIGIN, DESTINATION
                        FROM TT_TS_FLIGHT_BOOK WHERE ORDER_ID = ? AND AGENCY_ID = ? ORDER BY ID LIMIT 1""")
                .params(orderId, agencyCode)
                .query((rs, i) -> new FlightBookRow(rs.getInt(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6)))
                .optional();
    }

    public List<SegmentRow> findSegments(int flightBookId) {
        return jdbc.sql("""
                        SELECT PLATING_CARRIER, ORIGIN, DESTINATION FROM TT_TS_FB_SEGMENT_DETAIL
                        WHERE ID = ? ORDER BY SEGMENT_NO""")
                .param(flightBookId)
                .query((rs, i) -> new SegmentRow(rs.getString(1), rs.getString(2), rs.getString(3)))
                .list();
    }

    /** {@code [IS_DOMESTIC, IS_INTERNATIONAL]} of the airline "book" rules (RULE_TYPE 2) for a branch. */
    public List<int[]> findBranchBookRules(String carrier, String branchId, String airlineType) {
        return jdbc.sql("""
                        SELECT IS_DOMESTIC, IS_INTERNATIONAL FROM TT_TS_AIRLINE_RULES_MAP rule
                        LEFT JOIN TT_TS_AIRLINES air ON air.CONTENT_ID = rule.CONTENT_ID
                        LEFT JOIN TT_TS_AIRLINE_BRANCH branch ON branch.CONTENT_ID = rule.CONTENT_ID
                        WHERE rule.RULE_TYPE = '2' AND air.AIRLINE_CODE = ? AND branch.SEQUENCE = rule.SEQUENCE
                          AND branch.BRANCH_ID = ? AND rule.AIRLINE_TYPE = ?""")
                .params(carrier, branchId, airlineType)
                .query((rs, i) -> new int[]{rs.getInt(1), rs.getInt(2)}).list();
    }

    public Optional<Integer> findSupplierId(String supplierName) {
        return jdbc.sql("SELECT SUPPLIER_ID FROM TT_TS_SUPPLIER WHERE SUPPLIER_NAME = ? LIMIT 1")
                .param(supplierName).query(Integer.class).optional();
    }

    /** {@code [IS_DOMESTIC, IS_INTERNATIONAL]} of the airline "book" rules for an agency and its supplier. */
    public List<int[]> findAgencyBookRules(String agentId, String carrier, String airlineType, Integer supplierId) {
        return jdbc.sql("""
                        SELECT al_rt.IS_DOMESTIC, al_rt.IS_INTERNATIONAL FROM TT_TS_AIRLINES al
                        JOIN TT_TS_AIRLINE_RULES_MAP al_rt ON al_rt.CONTENT_ID = al.CONTENT_ID
                        LEFT JOIN TT_TS_AIRLINE_AGENCY al_ag ON al_ag.CONTENT_ID = al_rt.CONTENT_ID
                             AND al_ag.SEQUENCE = al_rt.SEQUENCE AND al_ag.AGENCY_ID = ?
                        WHERE al.AIRLINE_CODE = ? AND al_rt.RULE_TYPE = '2'
                          AND (al_rt.HAS_AGENCY_EXCLUDED = 0 OR al_ag.AGENCY_ID IS NOT NULL) AND al_rt.AIRLINE_TYPE = ?
                        UNION ALL
                        SELECT IS_DOMESTIC, IS_INTERNATIONAL FROM TT_TS_AIRLINES al
                        LEFT JOIN TT_TS_AIRLINE_RULES_MAP al_rt ON al_rt.CONTENT_ID = al.CONTENT_ID
                        LEFT JOIN TT_TS_AIRLINE_EXCLUDED_SUPPLIERS supp ON supp.CONTENT_ID = al_rt.CONTENT_ID
                             AND supp.SEQUENCE = al_rt.SEQUENCE
                        WHERE al.AIRLINE_CODE = ? AND al_rt.RULE_TYPE = '2' AND supp.SUPPLIER_ID = ? AND supp.IS_DELETED = 0""")
                .params(agentId, carrier, airlineType, carrier, supplierId)
                .query((rs, i) -> new int[]{rs.getInt(1), rs.getInt(2)}).list();
    }

    /** Country name of the airport; null when unknown. */
    public String findCountryOfAirport(String airportCode) {
        return jdbc.sql("""
                        SELECT b.COUNTRY_NAME FROM TT_AIRPORT_DETAILS a JOIN TT_COUNTRY b ON a.COUNTRY_ID = b.COUNTRY_ID
                        WHERE a.AIRPORT_CODE = ? LIMIT 1""")
                .param(airportCode).query(String.class).optional().orElse(null);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
