package com.odeysys.admin.report.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.dto.StatementRequest;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL of the admin statement report: the rows of {@code NEW_STMT_REPORT} (rebuilt by the database) of the branches or
 * agencies asked for (legacy {@code MyBookingDaoImpl.BuildBaseQueryStatementReportNewSearch} and procedure
 * {@code ZOHO_SHOW_STMT_REPORT}). Every filter is a bound parameter.
 */
@Repository
@RequiredArgsConstructor
public class StatementRepository {

    private static final String SELECT = """
            SELECT TOWTA.agencyName, TOWTA.branchName, TOWTA.OrgID, TOWTA.creationTime, TOWTA.productName,
                   TOWTA.transactionId, TOWTA.amount, TOWTA.transtype, TOWTA.WalletBalance, TOWTA.Status,
                   TOWTA.PnrNumber, TOWTA.TicketNumber, TOWTA.Route, TOWTA.PaxName, TOWTA.TotalPayable,
                   TOWTA.Discount, TOWTA.AirlineCode, COALESCE(U_FB.FIRST_NAME, U_TT.FIRST_NAME)""";

    private final JdbcClient jdbc;

    /** A row as stored; {@code type} 0 is a debit, {@code type}, {@code amount} and {@code walletBalance} may be null. */
    public record StatementRaw(String agencyName, String branchName, String orgId, Timestamp issued, String productName,
                               String transactionId, Float amount, Integer type, Float walletBalance, String status,
                               String pnr, String ticketNumber, String route, String paxName, String totalPayable,
                               String discount, String airlineCode, String initiatedBy) {
    }

    public long count(StatementRequest request, ReportOwners owners) {
        Query query = query(request, owners);
        if (query == null) {
            return 0;
        }
        Long total = jdbc.sql("SELECT COUNT(*)" + query.from()).params(query.params()).query(Long.class).single();
        return total == null ? 0 : total;
    }

    /** A page in issue order, as the legacy list. */
    public List<StatementRaw> find(StatementRequest request, ReportOwners owners, Page page) {
        return rows(request, owners, page, " ORDER BY TOWTA.creationTime");
    }

    /** Every row in the order of the legacy spreadsheet. */
    public List<StatementRaw> findForExport(StatementRequest request, ReportOwners owners) {
        return rows(request, owners, Page.of(0, null),
                " ORDER BY TOWTA.branchName, TOWTA.agencyName, TOWTA.creationTime, TOWTA.transactionId, TOWTA.Status");
    }

    /** When the statement table was last rebuilt; "" when unknown. */
    public String findLastModTime() {
        return jdbc.sql("SELECT last_mod_time FROM REPORT_TIME WHERE report_name = 'NEW_STMT_REPORT' LIMIT 1")
                .query((rs, i) -> {
                    Timestamp time = JdbcTimes.timestamp(rs, 1);
                    return time == null ? "" : time.toString();
                })
                .optional().orElse("");
    }

    private List<StatementRaw> rows(StatementRequest request, ReportOwners owners, Page page, String orderBy) {
        Query query = query(request, owners);
        if (query == null) {
            return List.of();
        }
        List<Object> params = new ArrayList<>(query.params());
        String sql = page.limit(SELECT + query.from() + orderBy, params);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new StatementRaw(rs.getString(1), rs.getString(2), rs.getString(3),
                        JdbcTimes.timestamp(rs, 4), rs.getString(5), rs.getString(6), floatOrNull(rs.getObject(7)),
                        rs.getObject(8) == null ? null : rs.getInt(8), floatOrNull(rs.getObject(9)), rs.getString(10),
                        rs.getString(11), rs.getString(12), rs.getString(13), rs.getString(14), rs.getString(15),
                        rs.getString(16), rs.getString(17), rs.getString(18)))
                .list();
    }

    private static Float floatOrNull(Object value) {
        return value == null ? null : ((Number) value).floatValue();
    }

    private static Query query(StatementRequest request, ReportOwners owners) {
        StringBuilder from = new StringBuilder("""
                 FROM NEW_STMT_REPORT TOWTA
                INNER JOIN TT_TS_TRANSACTION TT ON TOWTA.transactionId = TT.TRANSACTION_ID
                LEFT JOIN TT_TS_FLIGHT_BOOK FB ON FB.ID = (SELECT MAX(FB2.ID) FROM TT_TS_FLIGHT_BOOK FB2 WHERE FB2.ORDER_ID = TT.ORDER_ID)
                LEFT JOIN TT_USER U_FB ON U_FB.USER_ID = FB.LOGIN_ID
                LEFT JOIN TT_USER U_TT ON U_TT.USER_ID = TT.USER_ID
                WHERE TOWTA.creationTime BETWEEN ? AND ?""");
        List<Object> params = new ArrayList<>(List.of(request.invoiceFromDate() + " 00:00:00",
                request.invoiceToDate() + " 23:59:59"));
        if (!owners.append(from, params, "TOWTA.OrgID", "TOWTA.OrgID", "")) {
            return null;
        }
        return new Query(from.toString(), params);
    }

    private record Query(String from, List<Object> params) {
    }
}
