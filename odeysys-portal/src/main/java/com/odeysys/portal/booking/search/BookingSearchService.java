package com.odeysys.portal.booking.search;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.booking.search.BookingSearchDtos.BookingRow;
import com.odeysys.portal.booking.search.BookingSearchDtos.SearchRequest;
import com.odeysys.portal.booking.search.BookingSearchDtos.StatusOption;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * My bookings: the agency's flight orders. Port of legacy {@code SearchBookingAppServiceImpl},
 * {@code MyBookingService} / {@code MyBookingDaoImpl} (same joins, filters, grouping and pay-and-book rules). Every
 * filter is a bound parameter: legacy concatenated them, and a crafted e-mail or reference could escape the agency
 * filter.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingSearchService {

    static final String DATE_REQUIRED = "Date cannot be null or empty";
    static final String RANGE_TOO_LONG = "Please Choose Valid Date Between 6 Months";
    private static final int ON_HOLD = 3;
    private static final int LCC = 0;
    private static final int GDS = 1;
    private static final Set<String> GDS_SUPPLIERS = Set.of("amadeus", "galileo", "sabre", "tbo lcc");

    private final JdbcClient jdbc;

    /** Suppliers whose held bookings can be paid until the last ticketing date (legacy SupplierSettingsSingleton). */
    @Value("${odeysys.portal.time-limit-hold-suppliers:NDCWT}")
    private List<String> timeLimitHoldSuppliers;

    public List<StatusOption> statuses(String typeName) {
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

    public PaginatedResponse<BookingRow> search(PortalSessionUser user, SearchRequest request, int page, int size) {
        if (isBlank(request.startDate()) || isBlank(request.endDate())) {
            throw LegacyApiException.badRequest(DATE_REQUIRED);
        }
        LocalDate from;
        LocalDate to;
        try {
            from = LocalDate.parse(request.startDate().trim());
            to = LocalDate.parse(request.endDate().trim());
        } catch (DateTimeParseException e) {
            throw LegacyApiException.badRequest(DATE_REQUIRED);
        }
        if (ChronoUnit.DAYS.between(from, to) > 183) {
            throw LegacyApiException.badRequest(RANGE_TOO_LONG);
        }

        StringBuilder where = new StringBuilder();
        List<Object> params = new ArrayList<>(List.of(user.getAgencyCode()));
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

        Long total = jdbc.sql("SELECT COUNT(DISTINCT fb.ID)" + JOINS + where).params(params).query(Long.class).single();

        String sql = """
                SELECT aom.ORDER_ID, ANY_VALUE(CONCAT(aocm.FIRST_NAME, ' ', aocm.LAST_NAME)), fb.FB_BOOKING_REF_NO,
                       ANY_VALUE(fb.ID), ANY_VALUE(um.USER_ALIAS), DATE_FORMAT(aom.CREATION_TIME, '%Y-%m-%d'),
                       aom.ORDER_TOTAL, aom.ORDER_STATUS, ANY_VALUE(fb.BOOKING_STATUS), ANY_VALUE(fsd.VENDOR_TYPE),
                       ANY_VALUE(DATE_FORMAT(fb.LAST_TICKETING_DATE, '%Y-%m-%dT%H:%i:%s')), ANY_VALUE(fb.SUPPLIER_NAME)"""
                + JOINS + where
                + " GROUP BY aom.ID, aom.ORDER_ID, aom.ORDER_TYPE, aom.ORDER_STATUS, aom.CREATION_TIME, aom.ORDER_TOTAL,"
                + " fb.FB_BOOKING_REF_NO, aom.ORDER_CURRENCY, aocm.FIRST_NAME, aocm.LAST_NAME"
                + " ORDER BY aom.CREATION_TIME DESC";
        List<Object> pageParams = new ArrayList<>(params);
        if (page > 0 && size > 0) {
            sql += " LIMIT ?, ?";
            pageParams.add((page - 1) * size);
            pageParams.add(size);
        }
        record Raw(String orderId, String client, String ref, Integer flightId, String bookedBy, String orderDate,
                   float total, int orderStatus, int bookingStatus, int vendorType, String lastTicketing,
                   String supplier) {
        }
        List<Raw> raws = jdbc.sql(sql).params(pageParams)
                .query((rs, i) -> new Raw(rs.getString(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6), rs.getFloat(7),
                        rs.getInt(8), rs.getInt(9), rs.getInt(10), rs.getString(11), rs.getString(12)))
                .list();
        if (raws.isEmpty()) {
            // Legacy answered "nothing found" with a null payload.
            return new PaginatedResponse<>(null, total == null ? 0 : total);
        }
        List<BookingRow> rows = raws.stream().map(raw -> new BookingRow(raw.flightId(), raw.orderId(), raw.client(),
                raw.ref(), raw.bookedBy(), raw.orderDate(), raw.total(), raw.orderStatus(), raw.bookingStatus(),
                raw.vendorType(), raw.lastTicketing(),
                raw.bookingStatus() == ON_HOLD && payAndBookAllowed(user, raw.orderId()),
                payAndBookDisabled(raw.ref(), raw.bookingStatus(), raw.vendorType(), raw.lastTicketing(), raw.supplier())))
                .toList();
        return new PaginatedResponse<>(rows, total == null ? 0 : total);
    }

    private static void filter(StringBuilder where, List<Object> params, String value, String clause) {
        if (!isBlank(value)) {
            where.append(" AND ").append(clause);
            params.add(value.trim());
        }
    }

    // ---------------------------------------------------------------- pay and book

    /** Legacy {@code isPayAndBookDisabled}: only a held booking, still payable and not being transferred. */
    private boolean payAndBookDisabled(String bookingRef, int bookingStatus, int vendorType, String lastTicketing,
                                       String supplier) {
        Integer pendingTransfers = jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE FB_BOOKING_REF_NO = ? AND TRANSFER_PNR_REQUEST_STATUS = 0""")
                .param(bookingRef).query(Integer.class).single();
        if (pendingTransfers != null && pendingTransfers > 0) {
            return true;
        }
        if (bookingStatus != ON_HOLD) {
            return true;
        }
        if (vendorType == GDS || timeLimitHoldSuppliers.contains(supplier)) {
            return lastTicketing == null || LocalDateTime.parse(lastTicketing).isBefore(LocalDateTime.now());
        }
        return vendorType != LCC;
    }

    /**
     * Legacy {@code validatePayAndBook}: false when an airline "book" rule blocks the route (domestic or
     * international) for the agency, its branch or the supplier.
     */
    private boolean payAndBookAllowed(PortalSessionUser user, String orderId) {
        try {
            record Booking(int id, String supplier, String branchId, Integer tripType, String origin, String destination) {
            }
            Booking booking = jdbc.sql("""
                            SELECT ID, SUPPLIER_NAME, BRANCH_ID, TRIP_TYPE, ORIGIN, DESTINATION
                            FROM TT_TS_FLIGHT_BOOK WHERE ORDER_ID = ? AND AGENCY_ID = ? ORDER BY ID LIMIT 1""")
                    .params(orderId, user.getAgencyCode())
                    .query((rs, i) -> new Booking(rs.getInt(1), rs.getString(2), rs.getString(3),
                            (Integer) rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6)))
                    .optional().orElse(null);
            if (booking == null) {
                return false;
            }
            record Segment(String carrier, String origin, String destination) {
            }
            List<Segment> segments = jdbc.sql("""
                            SELECT PLATING_CARRIER, ORIGIN, DESTINATION FROM TT_TS_FB_SEGMENT_DETAIL
                            WHERE ID = ? ORDER BY SEGMENT_NO""")
                    .param(booking.id())
                    .query((rs, i) -> new Segment(rs.getString(1), rs.getString(2), rs.getString(3)))
                    .list();
            String carrier = segments.isEmpty() ? null : segments.get(0).carrier();
            String airlineType = booking.supplier() != null
                    && GDS_SUPPLIERS.contains(booking.supplier().toLowerCase()) ? "1" : "0";
            List<int[]> rules;
            if (booking.branchId() != null) {
                rules = jdbc.sql("""
                                SELECT IS_DOMESTIC, IS_INTERNATIONAL FROM TT_TS_AIRLINE_RULES_MAP rule
                                LEFT JOIN TT_TS_AIRLINES air ON air.CONTENT_ID = rule.CONTENT_ID
                                LEFT JOIN TT_TS_AIRLINE_BRANCH branch ON branch.CONTENT_ID = rule.CONTENT_ID
                                WHERE rule.RULE_TYPE = '2' AND air.AIRLINE_CODE = ? AND branch.SEQUENCE = rule.SEQUENCE
                                  AND branch.BRANCH_ID = ? AND rule.AIRLINE_TYPE = ?""")
                        .params(carrier, booking.branchId(), airlineType)
                        .query((rs, i) -> new int[]{rs.getInt(1), rs.getInt(2)}).list();
            } else {
                Integer supplierId = jdbc.sql("SELECT SUPPLIER_ID FROM TT_TS_SUPPLIER WHERE SUPPLIER_NAME = ? LIMIT 1")
                        .param(booking.supplier()).query(Integer.class).optional().orElse(null);
                if (supplierId == null) {
                    return false;
                }
                rules = jdbc.sql("""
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
                        .params(user.getAgentId(), carrier, airlineType, carrier, supplierId)
                        .query((rs, i) -> new int[]{rs.getInt(1), rs.getInt(2)}).list();
            }
            if (rules.isEmpty()) {
                return true;
            }
            int domestic = rules.get(0)[0];
            int international = rules.get(0)[1];
            List<String[]> legs = Objects.equals(booking.tripType(), 2)
                    ? segments.stream().map(s -> new String[]{s.origin(), s.destination()}).toList()
                    : List.<String[]>of(new String[]{booking.origin(), booking.destination()});
            for (String[] leg : legs) {
                String originCountry = countryOfAirport(leg[0]);
                String destinationCountry = countryOfAirport(leg[1]);
                boolean sameCountry = originCountry != null && originCountry.equals(destinationCountry);
                if ((sameCountry && domestic == 1) || (!sameCountry && international == 1)) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            log.error("[BookingSearchService][payAndBookAllowed] order {}", orderId, e);
            return false;
        }
    }

    private String countryOfAirport(String airportCode) {
        return jdbc.sql("""
                        SELECT b.COUNTRY_NAME FROM TT_AIRPORT_DETAILS a JOIN TT_COUNTRY b ON a.COUNTRY_ID = b.COUNTRY_ID
                        WHERE a.AIRPORT_CODE = ? LIMIT 1""")
                .param(airportCode).query(String.class).optional().orElse(null);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** Comma list helper kept for configuration binding of {@link #timeLimitHoldSuppliers}. */
    static List<String> splitList(String value) {
        return value == null ? List.of() : Arrays.stream(value.split(",")).map(String::trim)
                .filter(s -> !s.isEmpty()).collect(Collectors.toList());
    }
}
