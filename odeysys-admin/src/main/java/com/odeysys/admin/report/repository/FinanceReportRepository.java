package com.odeysys.admin.report.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The finance report: legacy's procedure {@code FINANCE_REPORT}, called with the values legacy gave it. The procedure
 * builds its own SQL from the organization codes and dates (all from the server), writes temporary tables, and logs each
 * call in {@code LOG_REPORT_HIT}, as it did for legacy.
 */
@Repository
@RequiredArgsConstructor
public class FinanceReportRepository {

    /** The statuses legacy always asked for. */
    static final String BOOKING_STATUSES = "2 , 5, 7, 8, 9, 12, 13, 15, 16";

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    /**
     * What to ask for.
     *
     * @param branchCodes  organization codes of the branches, comma separated
     * @param agencyCodes  of the agencies, "ALL", or null for the branches' own bookings only
     * @param limit        rows of a page, null for all
     * @param offset       rows before the page, null for all
     * @param actionType   "WebDisplay" or "Excel", logged by the procedure
     */
    public record Call(boolean refundDate, String from, String to, String branchCodes, String agencyCodes, Integer limit,
                       Integer offset, String actionType, Integer userId) {
    }

    /**
     * The procedure's three results.
     *
     * @param rows       its 65 columns, as the driver gives them
     * @param categories the distinct category names of the agencies, in the procedure's order
     */
    public record Result(List<Object[]> rows, long total, List<String> categories) {
    }

    /** Organization codes of the groups of the given type (2 branch, 3 agency), ordered. */
    public List<String> findCodes(List<Integer> groupIds, int organizationType) {
        if (groupIds.isEmpty()) {
            return List.of();
        }
        List<Object> params = new ArrayList<>(groupIds);
        params.add(organizationType);
        return jdbc.sql("SELECT ORGANIZATION_ID FROM TT_ORGANIZATION WHERE GROUP_ID IN ("
                        + String.join(", ", groupIds.stream().map(id -> "?").toList())
                        + ") AND ORGANIZATION_TYPE = ? ORDER BY ORGANIZATION_ID")
                .params(params).query(String.class).list();
    }

    public Result run(Call call) {
        return template.execute((ConnectionCallback<Result>) connection -> {
            try (CallableStatement statement = connection.prepareCall(
                    "{call FINANCE_REPORT(" + String.join(",", java.util.Collections.nCopies(35, "?")) + ")}")) {
                bind(statement, call);
                List<Object[]> rows = new ArrayList<>();
                long total = 0;
                List<String> categories = new ArrayList<>();
                int set = 0;
                boolean results = statement.execute();
                while (results || statement.getUpdateCount() != -1) {
                    if (results) {
                        try (ResultSet rs = statement.getResultSet()) {
                            int columns = rs.getMetaData().getColumnCount();
                            while (rs.next()) {
                                if (set == 0) {
                                    Object[] row = new Object[columns];
                                    for (int i = 0; i < columns; i++) {
                                        row[i] = rs.getObject(i + 1);
                                    }
                                    rows.add(row);
                                } else if (set == 1) {
                                    total += rs.getLong(1);
                                } else if (set == 2 && columns > 1) {
                                    String name = rs.getString(2);
                                    if (name != null && !name.isBlank() && !"null".equalsIgnoreCase(name.trim())
                                            && !categories.contains(name)) {
                                        categories.add(name);
                                    }
                                }
                            }
                        }
                        set++;
                    }
                    results = statement.getMoreResults();
                }
                return new Result(rows, total, categories);
            }
        });
    }

    private static void bind(CallableStatement statement, Call call) throws SQLException {
        List<Object> values = Arrays.asList(
                call.refundDate() ? "RefundDate" : "BookDate", call.from(), call.to(), call.branchCodes(), call.agencyCodes(),
                null, null, null, null, null, null, 0, null, null, null, null, null, null, // filters the procedure ignores
                null, null, null, null, null, null, null, // airline, airports, frequent flyer, passenger, agent, user
                0, 1, BOOKING_STATUSES, "BOOKING_STATUS", // flights, first segment
                call.limit(), call.offset(), "Y", 1, call.actionType(), call.userId());
        int[] integers = {12, 18, 25, 26, 27, 30, 31, 33, 35};
        for (int i = 0; i < values.size(); i++) {
            int index = i + 1;
            Object value = values.get(i);
            if (value == null) {
                statement.setNull(index, Arrays.stream(integers).anyMatch(n -> n == index) ? Types.INTEGER : Types.VARCHAR);
            } else {
                statement.setObject(index, value);
            }
        }
    }
}
