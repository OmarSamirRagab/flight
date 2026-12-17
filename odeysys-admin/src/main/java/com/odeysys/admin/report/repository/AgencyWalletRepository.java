package com.odeysys.admin.report.repository;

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
 * The agency wallet report: legacy's procedure {@code WALLET_REPORT}, called as legacy did. The procedure builds its SQL
 * from the organization codes (taken from the database) and the currency id, and only writes temporary tables.
 */
@Repository
@RequiredArgsConstructor
public class AgencyWalletRepository {

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    /** One organization as the procedure gives it. */
    public record Wallet(String code, String name, String parentGroupName, BigDecimal creditLimit, Integer creditTerms,
                         BigDecimal outstanding, BigDecimal topUpBalance, Integer daysToTermsDate, Integer parentGroup,
                         LocalDateTime firstTransaction, LocalDateTime lastTransaction, Boolean blocked,
                         Integer localCurrencyId, String currencyCode, Double rate, BigDecimal pendingTopUp,
                         String countryName, String stateName, String cityName, BigDecimal netAmount) {
    }

    /** The currency's code (legacy {@code getCurrencyShortNamebyID}). */
    public Optional<String> findCurrencyCode(int currencyId) {
        return jdbc.sql("SELECT CURRENCY_CODE FROM TT_CURRENCY WHERE CURRENCY_ID = ?").param(currencyId)
                .query(String.class).optional();
    }

    /**
     * @param branchCodes comma-separated branch codes
     * @param agencyCodes comma-separated agency codes, "ALL", or null for the branches themselves
     */
    public List<Wallet> run(String branchCodes, String agencyCodes, int currencyId, boolean showOutstanding) {
        return template.execute((ConnectionCallback<List<Wallet>>) connection -> {
            try (CallableStatement statement = connection.prepareCall("{CALL WALLET_REPORT(?, ?, ?, ?, ?)}")) {
                statement.setString(1, branchCodes);
                if (agencyCodes == null) {
                    statement.setNull(2, Types.VARCHAR);
                } else {
                    statement.setString(2, agencyCodes);
                }
                statement.setInt(3, currencyId);
                statement.setInt(4, showOutstanding ? 1 : 0);
                statement.setString(5, "");
                List<Wallet> wallets = new ArrayList<>();
                boolean results = statement.execute();
                while (!results && statement.getUpdateCount() != -1) {
                    results = statement.getMoreResults();
                }
                if (results) {
                    try (ResultSet rs = statement.getResultSet()) {
                        while (rs.next()) {
                            wallets.add(wallet(rs));
                        }
                    }
                }
                return wallets;
            }
        });
    }

    private static Wallet wallet(ResultSet rs) throws SQLException {
        return new Wallet(rs.getString("ORGANIZATION_CODE"), rs.getString("ORGANIZATION_NAME"),
                rs.getString("PARENT_GROUP_NAME"), rs.getBigDecimal("CREDIT_LIMIT"), integer(rs, "CREDIT_TERMS"),
                rs.getBigDecimal("ODEYSYS_OS"), rs.getBigDecimal("TOPUP_BALANCE"), integer(rs, "DATE_OUTSTANDING"),
                integer(rs, "GROUPID"), time(rs, "FIRST_TRANSACTION"), time(rs, "LAST_TRANSACTION"), blocked(rs),
                integer(rs, "LOCALCURRENCYID"), rs.getString("CURRENCYCODE"), decimal(rs, "RATE"),
                rs.getBigDecimal("PENDING_TOPUP_VALUE"), rs.getString("COUNTRY_NAME"), rs.getString("STATE_NAME"),
                rs.getString("CITY_NAME"), rs.getBigDecimal("NET_AMOUNT"));
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : (int) value;
    }

    private static Double decimal(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }

    private static Boolean blocked(ResultSet rs) throws SQLException {
        boolean value = rs.getBoolean("IS_BLOCKED");
        return rs.wasNull() ? null : value;
    }
}
