package com.odeysys.admin.report.repository;

import com.odeysys.admin.report.dto.WalletHistoryRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * An organization's wallet history: legacy's procedure {@code Agency_Wallet_History_Report}, called as legacy did (it
 * only writes a temporary table).
 */
@Repository
@RequiredArgsConstructor
public class WalletHistoryRepository {

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    /** The organization of a group: its code, type (2 branch, 3 agency) and parent group. */
    public record Organization(String code, int type, Integer parentGroup) {
    }

    /** The procedure's lines and its count of every line. */
    public record Result(List<WalletHistoryRow> rows, long total) {
    }

    /** Legacy {@code getOrganizationIdFromGroupId}: the group's organization, whatever its status. */
    public Optional<Organization> findOrganization(int groupId) {
        return jdbc.sql("""
                        SELECT om.ORGANIZATION_ID, om.ORGANIZATION_TYPE, gm.PARENT_GROUP FROM TT_USER_GROUP gm
                        JOIN TT_ORGANIZATION om ON om.GROUP_ID = gm.GROUP_ID WHERE gm.GROUP_ID = ?
                        ORDER BY om.ORGANIZATION_ID LIMIT 1""")
                .param(groupId)
                .query((rs, n) -> new Organization(rs.getString(1), rs.getInt(2), rs.getObject(3, Integer.class)))
                .optional();
    }

    /**
     * @param organization the organization's code, or null (the procedure then gives only an empty "End Balance")
     * @param limit        lines of a page, null for all
     * @param offset       lines before the page, null for all
     */
    public Result run(String organization, LocalDateTime from, LocalDateTime to, Integer limit, Integer offset) {
        return template.execute((ConnectionCallback<Result>) connection -> {
            try (CallableStatement statement = connection.prepareCall(
                    "{CALL Agency_Wallet_History_Report(?, ?, ?, ?, ?)}")) {
                if (organization == null) {
                    statement.setNull(1, Types.VARCHAR);
                } else {
                    statement.setString(1, organization);
                }
                statement.setTimestamp(2, Timestamp.valueOf(from));
                statement.setTimestamp(3, Timestamp.valueOf(to));
                setInteger(statement, 4, limit);
                setInteger(statement, 5, offset);
                List<WalletHistoryRow> rows = new ArrayList<>();
                long total = 0;
                int set = 0;
                boolean results = statement.execute();
                while (results || statement.getUpdateCount() != -1) {
                    if (results) {
                        try (ResultSet rs = statement.getResultSet()) {
                            while (rs.next()) {
                                if (set == 0) {
                                    rows.add(row(rs));
                                } else if (set == 1) {
                                    total = rs.getLong("TOTAL_COUNT");
                                }
                            }
                        }
                        set++;
                    }
                    results = statement.getMoreResults();
                }
                return new Result(rows, total);
            }
        });
    }

    private static void setInteger(CallableStatement statement, int index, Integer value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    private static WalletHistoryRow row(ResultSet rs) throws SQLException {
        Timestamp created = rs.getTimestamp("CREATION_TIME");
        return new WalletHistoryRow(rs.getInt("id"), created == null ? null : created.getTime(),
                rs.getString("AGENCY_ID"), rs.getString("ORDER_ID"), rs.getString("TRANSACTION_ID"),
                rs.getString("TYPE"), amount(rs.getBigDecimal("Credit_Amount")),
                amount(rs.getBigDecimal("Debit_Amount")), rs.getString("CURRENCY"));
    }

    private static double amount(BigDecimal value) {
        return value == null ? 0.0 : value.doubleValue();
    }
}
