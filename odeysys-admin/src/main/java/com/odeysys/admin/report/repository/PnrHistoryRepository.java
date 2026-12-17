package com.odeysys.admin.report.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.PnrHistoryRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * PNR imports of legacy's view {@code RV_PNRIMPORT_HISTORY}, filtered as legacy's {@code BookingSchadulerManger}: the
 * chosen agencies (whatever the branches), every active approved agency of the branches, or the branches' own imports.
 */
@Repository
@RequiredArgsConstructor
public class PnrHistoryRepository {

    private final JdbcClient jdbc;

    /**
     * @param agencyIds the chosen agencies, [-11] for every agency of the branches, none for the branches' own imports
     */
    public record Filter(List<Integer> branchIds, List<Integer> agencyIds, LocalDateTime from, LocalDateTime to) {
    }

    /** Newest first; a page without limit is every import. */
    public List<PnrHistoryRow> find(Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT BRANCHNAME, AGENCYCODE, AGENCYNAME, AGENTNAME, SP_PNR, SUPPLIERNAME, IMPORT_DATE_TIME, PCC_ID,
                    PNR_CREATED_BY_OFFICE_ID FROM RV_PNRIMPORT_HISTORY""");
        if (!where(filter, sql, params)) {
            return List.of();
        }
        sql.append(" ORDER BY IMPORT_DATE_TIME DESC, ID DESC");
        return jdbc.sql(page.limit(sql.toString(), params)).params(params).query(PnrHistoryRepository::row).list();
    }

    public long count(Filter filter) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM RV_PNRIMPORT_HISTORY");
        if (!where(filter, sql, params)) {
            return 0;
        }
        return jdbc.sql(sql.toString()).params(params).query(Long.class).single();
    }

    /** False when nothing can match (no branch). */
    private static boolean where(Filter filter, StringBuilder sql, List<Object> params) {
        if (filter.branchIds().isEmpty()) {
            return false;
        }
        if (filter.agencyIds().contains(ReportOwners.ALL_AGENCIES)) {
            sql.append(" WHERE AGENCY_ID IN (SELECT gm.GROUP_ID FROM TT_USER_GROUP gm JOIN TT_ORGANIZATION org")
                    .append(" ON org.GROUP_ID = gm.GROUP_ID WHERE gm.PARENT_GROUP IN (").append(marks(filter.branchIds()))
                    .append(") AND org.APPROVAL_STATUS = 1 AND org.STATUS = 1)");
            params.addAll(filter.branchIds());
        } else if (!filter.agencyIds().isEmpty()) {
            sql.append(" WHERE AGENCY_ID IN (").append(marks(filter.agencyIds())).append(')');
            filter.agencyIds().forEach(id -> params.add(String.valueOf(id)));
        } else {
            sql.append(" WHERE BRANCH_ID IN (").append(marks(filter.branchIds())).append(") AND AGENCY_ID = '0'");
            filter.branchIds().forEach(id -> params.add(String.valueOf(id)));
        }
        sql.append(" AND IMPORT_DATE_TIME BETWEEN ? AND ?");
        params.add(filter.from());
        params.add(filter.to());
        return true;
    }

    private static String marks(List<Integer> ids) {
        return String.join(", ", Collections.nCopies(ids.size(), "?"));
    }

    private static PnrHistoryRow row(ResultSet rs, int rowNum) throws SQLException {
        Timestamp imported = rs.getTimestamp("IMPORT_DATE_TIME");
        int pcc = rs.getInt("PCC_ID");
        Integer pccId = rs.wasNull() ? null : pcc;
        return new PnrHistoryRow(rs.getString("BRANCHNAME"), rs.getString("AGENCYCODE"), rs.getString("AGENCYNAME"),
                rs.getString("AGENTNAME"), rs.getString("SP_PNR"), rs.getString("SUPPLIERNAME"),
                imported == null ? null : imported.toString(), pccId,
                rs.getString("PNR_CREATED_BY_OFFICE_ID"));
    }
}
