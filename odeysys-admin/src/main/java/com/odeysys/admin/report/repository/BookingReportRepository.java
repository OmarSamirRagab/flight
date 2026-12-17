package com.odeysys.admin.report.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.BookingReportRequest;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL of the admin booking report (legacy {@code MyBookingDaoImpl.getReportBookingReportSearchResultSql}, product type
 * 0, retail clients): one line per flight booking, as legacy's grouping. Every filter is a bound parameter.
 */
@Repository
@RequiredArgsConstructor
public class BookingReportRepository {

    private final JdbcClient jdbc;

    public record BookingRaw(String bookingRefNo, String clientName, Timestamp created, Timestamp tripStart, Integer pax,
                             String agentName, String status, String orderId, String invoiceNo, String agencyId,
                             String branchName, String agencyName) {
    }

    public long count(BookingReportRequest request, ReportOwners owners) {
        Query query = query(request, owners);
        if (query == null) {
            return 0;
        }
        Long total = jdbc.sql("SELECT COUNT(*) FROM (" + query.sql() + ") counted").params(query.params())
                .query(Long.class).single();
        return total == null ? 0 : total;
    }

    /** Newest first (legacy had no order). */
    public List<BookingRaw> find(BookingReportRequest request, ReportOwners owners, Page page) {
        Query query = query(request, owners);
        if (query == null) {
            return List.of();
        }
        List<Object> params = new ArrayList<>(query.params());
        String sql = page.limit(query.sql() + " ORDER BY created DESC, ref", params);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new BookingRaw(rs.getString(1), rs.getString(2), JdbcTimes.timestamp(rs, 3),
                        JdbcTimes.timestamp(rs, 4), rs.getObject(5) == null ? null : rs.getInt(5), rs.getString(6),
                        rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11),
                        rs.getString(12)))
                .list();
    }

    private static Query query(BookingReportRequest request, ReportOwners owners) {
        StringBuilder sql = new StringBuilder("""
                SELECT FB.FB_BOOKING_REF_NO AS ref, ANY_VALUE(CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME)),
                       ANY_VALUE(FB.CREATION_TIME) AS created,
                       ANY_VALUE((SELECT SUBFS.TRAVEL_DATE FROM TT_TS_FB_SEGMENT_DETAIL SUBFS
                        WHERE SUBFS.FB_BOOKING_REF_NO = FB.FB_BOOKING_REF_NO AND SUBFS.SEGMENT_NO = 1 LIMIT 1)),
                       ANY_VALUE(FB.NO_OF_PASSENGER), ANY_VALUE(U.FIRST_NAME), ANY_VALUE(EV.VALUE), ANY_VALUE(FB.ORDER_ID),
                       ANY_VALUE(FI.INVOICE_NUMBER), ANY_VALUE(AO.AGENCY_ID), ANY_VALUE(BG.GROUP_NAME),
                       ANY_VALUE(AG.GROUP_NAME)
                FROM TT_TS_FLIGHT_BOOK FB
                JOIN TT_TS_FB_INVOICE_DETAIL FI ON FI.FB_BOOKING_REF_NO = FB.FB_BOOKING_REF_NO
                JOIN TT_TS_FB_SEGMENT_DETAIL FS ON FS.FB_BOOKING_REF_NO = FB.FB_BOOKING_REF_NO
                JOIN TT_TS_AGENT_ORDER AO ON AO.ORDER_ID = FB.ORDER_ID
                JOIN TT_TS_AGENT_ORDER_CUSTOMER AC ON AC.ID = AO.ID
                JOIN TT_TS_AGENT_ORDER_PRODUCT_REF APR ON APR.ID = AO.ID
                JOIN TT_USER U ON U.USER_ID = FB.CREATED_BY
                JOIN TT_TS_FB_PASSENGER_DETAIL FBPD ON FBPD.FB_BOOKING_REF_NO = FB.FB_BOOKING_REF_NO
                JOIN TT_TS_FB_PAX_SEG_BOOK_DETAIL FBSBD ON FBSBD.FB_BOOKING_REF_NO = FB.FB_BOOKING_REF_NO
                JOIN TT_ENUM_VALUES EV ON EV.TYPE_NAME = 'BOOKING_STATUS' AND EV.INT_CODE = FB.BOOKING_STATUS
                LEFT JOIN TT_ORGANIZATION BO ON BO.ORGANIZATION_ID = AO.BRANCH_ID
                LEFT JOIN TT_USER_GROUP BG ON BG.GROUP_ID = BO.GROUP_ID
                LEFT JOIN TT_ORGANIZATION AGO ON AGO.ORGANIZATION_ID = AO.AGENCY_ID
                LEFT JOIN TT_USER_GROUP AG ON AG.GROUP_ID = AGO.GROUP_ID
                WHERE FB.CREATION_TIME BETWEEN ? AND ? AND AC.CUSTOMER_TYPE = 0 AND APR.ORDER_TYPE = 0""");
        List<Object> params = new ArrayList<>(List.of(request.fromBookingDate() + " 00:00:00",
                request.toBookingDate() + " 23:59:59"));
        add(sql, params, request.invoiceNo(), " AND FI.INVOICE_NUMBER = ?");
        add(sql, params, request.ticketNumber(), " AND FBSBD.TICKET_NO = ?");
        if (notBlank(request.clientName())) {
            sql.append(" AND LOWER(CONCAT(AC.FIRST_NAME, ' ', AC.LAST_NAME)) LIKE LOWER(?)");
            params.add(request.clientName().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        add(sql, params, request.email(), " AND LOWER(AC.EMAIL_ID) = LOWER(?)");
        add(sql, params, request.phoneNumber(), " AND LOWER(AC.MOBILE_NO) = LOWER(?)");
        add(sql, params, request.bookingRef(), " AND FB.FB_BOOKING_REF_NO = ?");
        if (!owners.append(sql, params, "AO.AGENCY_ID", "AO.BRANCH_ID",
                " AND (AO.AGENCY_ID IS NULL OR AO.AGENCY_ID = 'null')")) {
            return null;
        }
        add(sql, params, request.startTripDate(), " AND DATE(FS.TRAVEL_DATE) = ?");
        add(sql, params, request.endTripDate(), " AND DATE(FS.TRAVEL_DATE) = ?");
        add(sql, params, request.airlinePNR(), " AND FS.AIRLINE_PNR = ?");
        add(sql, params, request.ticketStatusId(), " AND FB.BOOKING_STATUS = ?");
        sql.append(" GROUP BY FB.FB_BOOKING_REF_NO");
        return new Query(sql.toString(), params);
    }

    private static void add(StringBuilder sql, List<Object> params, String value, String clause) {
        if (notBlank(value)) {
            sql.append(clause);
            params.add(value.trim());
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private record Query(String sql, List<Object> params) {
    }
}
