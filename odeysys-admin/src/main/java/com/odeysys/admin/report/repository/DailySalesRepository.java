package com.odeysys.admin.report.repository;

import com.odeysys.admin.report.dto.DailySalesRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/**
 * The daily sales report: legacy's procedure {@code DAILY_SALES_REPORT} (bookings, later payments and refunds of one
 * agency, or of a branch's own bookings), called as legacy did with bound values. It writes temporary tables only.
 */
@Repository
@RequiredArgsConstructor
public class DailySalesRepository {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcClient jdbc;

    /** The organization code (AG..., BR...) of a group. */
    public Optional<String> findOrganizationId(int groupId) {
        return jdbc.sql("SELECT ORGANIZATION_ID FROM TT_ORGANIZATION WHERE GROUP_ID = ? ORDER BY ORGANIZATION_ID LIMIT 1")
                .params(groupId).query(String.class).optional();
    }

    /** In the procedure's order (booking time). */
    public List<DailySalesRow> find(String organizationId, LocalDate from, LocalDate to) {
        return jdbc.sql("CALL DAILY_SALES_REPORT(?, ?, ?)")
                .params(organizationId, from + " 00:00:00", to + " 23:59:59")
                .query((rs, i) -> new DailySalesRow(rs.getString(1), rs.getString(2), rs.getString(3), time(rs, 4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getString(10), time(rs, 11), rs.getString(12), integer(rs, 13), rs.getString(14),
                        rs.getString(15), number(rs, 16), number(rs, 17), number(rs, 18), number(rs, 19), number(rs, 20),
                        number(rs, 21), number(rs, 22), number(rs, 23), number(rs, 24), rs.getString(27),
                        rs.getString(25), rs.getString(26)))
                .list();
    }

    private static String time(ResultSet rs, int column) throws SQLException {
        Timestamp time = rs.getTimestamp(column);
        return time == null ? null : time.toLocalDateTime().format(TIME);
    }

    private static Integer integer(ResultSet rs, int column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Double number(ResultSet rs, int column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
