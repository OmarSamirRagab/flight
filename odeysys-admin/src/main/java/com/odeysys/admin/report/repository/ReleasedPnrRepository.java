package com.odeysys.admin.report.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.ReleasedPnrRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** SQL of the released PNR report (legacy {@code AdminBookingDaoImpl}), every value bound (legacy put them in the SQL). */
@Repository
@RequiredArgsConstructor
public class ReleasedPnrRepository {

    private static final String FROM = " FROM TT_TS_RELEASED_PNR_DETAILS r"
            + " JOIN TT_USER_GROUP ugB ON r.BRANCH_GROUP_ID = ugB.GROUP_ID"
            + " LEFT JOIN TT_USER_GROUP ugA ON r.AGENCY_GROUP_ID = ugA.GROUP_ID"
            + " WHERE r.RELEASED_TIME BETWEEN ? AND ?";

    private final JdbcClient jdbc;

    /** The PNRs that are listed (legacy also counted those whose branch is gone). */
    public long count(LocalDate from, LocalDate to, String orderId, String bookingRef) {
        List<Object> params = new ArrayList<>();
        String where = where(from, to, orderId, bookingRef, params);
        Long total = jdbc.sql("SELECT COUNT(*)" + FROM + where).params(params).query(Long.class).single();
        return total == null ? 0 : total;
    }

    /** Newest first, as legacy. */
    public List<ReleasedPnrRow> find(LocalDate from, LocalDate to, String orderId, String bookingRef, Page page) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT r.USERNAME, r.ORDER_ID, r.FB_BOOKING_REF_NO, r.SUPPLIER_NAME, r.SUPPLIER_PNR, ugB.GROUP_NAME,"
                + " COALESCE(ugA.GROUP_NAME, ''), r.SERVICE_TYPE, r.RELEASED_TIME" + FROM
                + where(from, to, orderId, bookingRef, params) + " ORDER BY r.RELEASED_TIME DESC, r.CONTENT_ID DESC";
        return jdbc.sql(page.limit(sql, params)).params(params)
                .query((rs, i) -> {
                    Timestamp released = rs.getTimestamp(9);
                    return new ReleasedPnrRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), String.valueOf(released));
                })
                .list();
    }

    private static String where(LocalDate from, LocalDate to, String orderId, String bookingRef, List<Object> params) {
        params.add(from + " 00:00:00");
        params.add(to + " 23:59:59");
        StringBuilder sql = new StringBuilder();
        if (orderId != null && !orderId.isBlank()) {
            sql.append(" AND r.ORDER_ID = ?");
            params.add(orderId.trim());
        }
        if (bookingRef != null && !bookingRef.isBlank()) {
            sql.append(" AND r.FB_BOOKING_REF_NO = ?");
            params.add(bookingRef.trim());
        }
        return sql.toString();
    }
}
