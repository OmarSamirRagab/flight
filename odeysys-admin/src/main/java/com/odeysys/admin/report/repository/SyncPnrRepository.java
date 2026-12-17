package com.odeysys.admin.report.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.SyncPnrRequest;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/** SQL of the sync PNR report (legacy {@code MyBookingDaoImpl.getReportSyncPNRSearchResultSql}), every value bound. */
@Repository
@RequiredArgsConstructor
public class SyncPnrRepository {

    private static final String FROM = " FROM TT_TS_FB_SYNC_PNR_HISTORY h JOIN TT_USER u ON u.USER_ID = h.SYNC_BY"
            + " WHERE h.SYNC_DATE_TIME BETWEEN ? AND ?";

    private final JdbcClient jdbc;

    public record SyncRaw(String orderId, String bookingRef, Integer syncCount, String pnr, Timestamp synced,
                          Integer pccId, String userName, String recordData) {
    }

    /** The syncs that are listed (legacy also counted those whose user is gone). */
    public long count(SyncPnrRequest request) {
        List<Object> params = new ArrayList<>();
        String where = where(request, params);
        Long total = jdbc.sql("SELECT COUNT(*)" + FROM + where).params(params).query(Long.class).single();
        return total == null ? 0 : total;
    }

    /** Newest first (legacy had no order). */
    public List<SyncRaw> find(SyncPnrRequest request, Page page) {
        List<Object> params = new ArrayList<>();
        String sql = """
                SELECT h.ORDER_ID, h.FB_BOOKING_REF_NO, h.SYNC_COUNT, h.SP_PNR, h.SYNC_DATE_TIME, h.SYNC_PCC_ID,
                       CONCAT(COALESCE(u.FIRST_NAME, ''), ' ', COALESCE(u.LAST_NAME, '')), h.FB_RECORD_DATA""" + FROM
                + where(request, params) + " ORDER BY h.SYNC_DATE_TIME DESC, h.ID DESC";
        return jdbc.sql(page.limit(sql, params)).params(params)
                .query((rs, i) -> new SyncRaw(rs.getString(1), rs.getString(2), integer(rs, 3), rs.getString(4),
                        JdbcTimes.timestamp(rs, 5), integer(rs, 6), rs.getString(7), rs.getString(8)))
                .list();
    }

    private static String where(SyncPnrRequest request, List<Object> params) {
        params.add(request.fromDate() + " 00:00:00");
        params.add(request.toDate() + " 23:59:59");
        StringBuilder sql = new StringBuilder();
        if (request.orderId() != null && !request.orderId().isBlank()) {
            sql.append(" AND h.ORDER_ID = ?");
            params.add(request.orderId().trim());
        }
        if (request.bookingReference() != null && !request.bookingReference().isBlank()) {
            sql.append(" AND h.FB_BOOKING_REF_NO = ?");
            params.add(request.bookingReference().trim());
        }
        return sql.toString();
    }

    private static Integer integer(ResultSet rs, int column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
