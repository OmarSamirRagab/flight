package com.odeysys.admin.report.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.TransferPnrRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL of the transfer PNR report, in place of legacy procedure {@code TRANSFER_PNR_REPORT}: the transfers whose source or
 * target agency is one of those asked for, or under one of the branches; every value bound (the procedure put them in
 * its SQL).
 */
@Repository
@RequiredArgsConstructor
public class TransferPnrRepository {

    private static final String FROM = """
             FROM TT_TS_TRANSFER_PNR_REQUEST t
            JOIN TT_ENUM_VALUES t_s ON t.TRANSFER_PNR_REQUEST_STATUS = t_s.INT_CODE AND t_s.TYPE_NAME = 'TRANSFER_PNR_REQUEST_STATUS'
            JOIN TT_TS_FLIGHT_BOOK fb ON fb.FB_BOOKING_REF_NO = t.FB_BOOKING_REF_NO
            JOIN TT_ENUM_VALUES fb_s ON fb.BOOKING_STATUS = fb_s.INT_CODE AND fb_s.TYPE_NAME = 'BOOKING_STATUS'
            JOIN TT_ORGANIZATION from_ag ON from_ag.ORGANIZATION_ID = t.FROM_AGENCY
            JOIN TT_USER_GROUP from_ag_name ON from_ag_name.GROUP_ID = from_ag.GROUP_ID
            JOIN TT_USER_GROUP from_br_name ON from_ag_name.PARENT_GROUP = from_br_name.GROUP_ID
            JOIN TT_ORGANIZATION from_br ON from_br.GROUP_ID = from_br_name.GROUP_ID
            JOIN TT_ORGANIZATION to_ag ON to_ag.ORGANIZATION_ID = t.TO_AGENCY
            JOIN TT_USER_GROUP to_ag_name ON to_ag_name.GROUP_ID = to_ag.GROUP_ID
            JOIN TT_USER_GROUP to_br_name ON to_ag_name.PARENT_GROUP = to_br_name.GROUP_ID
            JOIN TT_ORGANIZATION to_br ON to_br.GROUP_ID = to_br_name.GROUP_ID
            JOIN TT_USER created_by ON created_by.USER_ID = t.CREATED_BY
            WHERE t.CREATION_TIME BETWEEN ? AND ?""";

    private final JdbcClient jdbc;

    public long count(ReportOwners owners, LocalDate from, LocalDate to) {
        List<Object> params = new ArrayList<>();
        String where = where(owners, from, to, params);
        Long total = jdbc.sql("SELECT COUNT(*)" + FROM + where).params(params).query(Long.class).single();
        return total == null ? 0 : total;
    }

    /** Last changed first, as legacy. */
    public List<TransferPnrRow> find(ReportOwners owners, LocalDate from, LocalDate to, Page page) {
        List<Object> params = new ArrayList<>();
        String sql = """
                SELECT t.FB_BOOKING_REF_NO, t.PNR, t.FROM_AGENCY, from_ag_name.GROUP_NAME, t.TO_AGENCY, to_ag_name.GROUP_NAME,
                       t.LAST_MOD_TIME, t_s.VALUE, created_by.FIRST_NAME""" + FROM + where(owners, from, to, params)
                + " ORDER BY t.LAST_MOD_TIME DESC, t.ID DESC";
        return jdbc.sql(page.limit(sql, params)).params(params)
                .query((rs, i) -> {
                    Timestamp time = rs.getTimestamp(7);
                    return new TransferPnrRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), time == null ? null : time.toString(), rs.getString(8),
                            rs.getString(9));
                })
                .list();
    }

    private static String where(ReportOwners owners, LocalDate from, LocalDate to, List<Object> params) {
        params.add(from + " 00:00:00");
        params.add(to + " 23:59:59");
        List<Integer> agencies = owners.agencyIds().stream().filter(id -> id != ReportOwners.ALL_AGENCIES).toList();
        if (!agencies.isEmpty()) {
            // legacy then ignored the branches
            return " AND (" + in("from_ag.GROUP_ID", agencies, params) + " OR " + in("to_ag.GROUP_ID", agencies, params) + ")";
        }
        if (owners.branchIds().contains(ReportOwners.ALL_AGENCIES)) {
            return "";
        }
        return " AND (" + in("from_br_name.GROUP_ID", owners.branchIds(), params) + " OR "
                + in("to_br_name.GROUP_ID", owners.branchIds(), params) + ")";
    }

    private static String in(String column, List<Integer> ids, List<Object> params) {
        if (ids.isEmpty()) {
            return "1 = 0";
        }
        params.addAll(ids);
        return column + " IN (" + String.join(", ", ids.stream().map(id -> "?").toList()) + ")";
    }
}
