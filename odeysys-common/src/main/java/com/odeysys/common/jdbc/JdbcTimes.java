package com.odeysys.common.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * Reads DATETIME columns without the driver's time-zone conversion. {@code ResultSet.getTimestamp} rejects a local
 * time that does not exist in the JVM zone (e.g. {@code 00:00} on a day Egypt moves its clocks from 00:00 to 01:00:
 * "HOUR_OF_DAY: 0 -> 1"), and date-only columns (rule dates, passport expiry, ...) are stored at exactly 00:00.
 * The legacy database stores local wall-clock times, so they are read as {@link LocalDateTime}.
 */
public final class JdbcTimes {

    private JdbcTimes() {
    }

    public static LocalDateTime localDateTime(ResultSet rs, int column) throws SQLException {
        return rs.getObject(column, LocalDateTime.class);
    }

    /**
     * Drop-in for {@code rs.getTimestamp(column)}. A wall-clock time inside a daylight-saving gap becomes the first
     * valid instant after it (00:00 becomes 01:00 that day); the date is unchanged.
     */
    public static Timestamp timestamp(ResultSet rs, int column) throws SQLException {
        LocalDateTime value = localDateTime(rs, column);
        return value == null ? null : Timestamp.valueOf(value);
    }
}
