package com.odeysys.admin.report.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The AR ledger: legacy's procedures, called as legacy's {@code MyBookingDaoImpl.getLedgerReports} did (they only write
 * temporary tables): {@code AR_LEDGER_REPORT} for one organization, {@code GET_ALL_TRANSACTIONS_PER_BRANCH} for every
 * agency of a branch, {@code GET_ALL_TRANSACTIONS_ALL_ORGANIZATIONS} for every organization.
 */
@Repository
@RequiredArgsConstructor
public class LedgerRepository {

    private final JdbcTemplate template;

    /** One line as the procedure gives it; passengers and tickets "-"-joined, null when the procedure has none. */
    public record Line(String creationTime, String organizationName, String organizationId, String spPnr,
                       String airlinePnr, String orderId, String bookingReference, String supplier, String iataName,
                       String type, String passengers, String tickets, BigDecimal credit, BigDecimal debit,
                       BigDecimal runningBalance, String currency) {
    }

    /** The lines and the procedure's count of every line. */
    public record Result(List<Line> lines, long total) {
    }

    /** -1 as legacy: every line. */
    public static final int ALL = -1;

    /** @param organization one organization's code */
    public Result organization(String organization, LocalDateTime from, LocalDateTime to, int limit, int offset) {
        return call("{CALL AR_LEDGER_REPORT(?, ?, ?, ?, ?, ?)}", organization, from, to, limit, offset);
    }

    /** @param branch the branch's code */
    public Result branchAgencies(String branch, LocalDateTime from, LocalDateTime to, int limit, int offset) {
        return call("{CALL GET_ALL_TRANSACTIONS_PER_BRANCH(?, ?, ?, ?, ?, ?)}", branch, from, to, limit, offset);
    }

    public Result allOrganizations(LocalDateTime from, LocalDateTime to, int limit, int offset) {
        return call("{CALL GET_ALL_TRANSACTIONS_ALL_ORGANIZATIONS(?, ?, ?, ?, ?)}", null, from, to, limit, offset);
    }

    private Result call(String sql, String organization, LocalDateTime from, LocalDateTime to, int limit, int offset) {
        return template.execute((ConnectionCallback<Result>) connection -> {
            try (CallableStatement statement = connection.prepareCall(sql)) {
                int index = 1;
                if (organization != null) {
                    statement.setString(index++, organization);
                }
                statement.setTimestamp(index++, Timestamp.valueOf(from));
                statement.setTimestamp(index++, Timestamp.valueOf(to));
                statement.setInt(index++, limit);
                statement.setInt(index++, offset);
                statement.setString(index, "Y");
                List<Line> lines = new ArrayList<>();
                long total = 0;
                int set = 0;
                boolean results = statement.execute();
                while (results || statement.getUpdateCount() != -1) {
                    if (results) {
                        try (ResultSet rs = statement.getResultSet()) {
                            if (set == 0) {
                                Set<String> labels = labels(rs.getMetaData());
                                while (rs.next()) {
                                    lines.add(line(rs, labels));
                                }
                            } else if (set == 1 && rs.next()) {
                                total = rs.getLong("total_count");
                            }
                        }
                        set++;
                    }
                    results = statement.getMoreResults();
                }
                return new Result(lines, total);
            }
        });
    }

    private static Set<String> labels(ResultSetMetaData meta) throws SQLException {
        Set<String> labels = new HashSet<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            labels.add(meta.getColumnLabel(i).toUpperCase(Locale.ROOT));
        }
        return labels;
    }

    private static Line line(ResultSet rs, Set<String> labels) throws SQLException {
        return new Line(rs.getString("CREATION_TIME"), rs.getString("ORGANIZATION_NAME"), rs.getString("ORGANIZATION_ID"),
                rs.getString("SP_PNR"), rs.getString("AIRLINE_PNR"), rs.getString("ORDER_ID"),
                rs.getString("Booking_Reference"), rs.getString("SUPPLIER"), rs.getString("IATA_NAME"),
                rs.getString("TYPE"), optional(rs, labels, "PASSENGERS"), optional(rs, labels, "TICKETS"),
                rs.getBigDecimal("Credit_Amount"), rs.getBigDecimal("Debit_Amount"), rs.getBigDecimal("Running_Balance"),
                rs.getString("CURRENCY"));
    }

    /** The all-agency procedures have no passenger or ticket column (legacy then failed with 500). */
    private static String optional(ResultSet rs, Set<String> labels, String column) throws SQLException {
        return labels.contains(column) ? rs.getString(column) : null;
    }
}
