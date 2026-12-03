package com.odeysys.common.security.password.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/** Recent password hashes of a user ({@code TT_USER_PASSWORD_HISTORY}). */
@Repository
@RequiredArgsConstructor
public class PasswordHistoryRepository {

    private final JdbcClient jdbc;

    /** The newest {@code limit} hashes, newest first. */
    public List<String> recentHashes(int userId, int limit) {
        return jdbc.sql("""
                        SELECT PASSWORD_HASH FROM TT_USER_PASSWORD_HISTORY
                        WHERE USER_ID = ? ORDER BY CREATION_TIME DESC LIMIT ?""")
                .params(userId, limit)
                .query(String.class)
                .list();
    }

    public void insert(int userId, String passwordHash) {
        jdbc.sql("INSERT INTO TT_USER_PASSWORD_HISTORY (USER_ID, PASSWORD_HASH, CREATION_TIME) VALUES (?, ?, ?)")
                .params(userId, passwordHash, Timestamp.valueOf(LocalDateTime.now()))
                .update();
    }

    /** Deletes all but the newest {@code keep} rows of the user. */
    public void keepNewest(int userId, int keep) {
        // MySQL cannot LIMIT inside IN (subquery) directly; the derived table works around it.
        jdbc.sql("""
                        DELETE FROM TT_USER_PASSWORD_HISTORY
                        WHERE USER_ID = ? AND ID NOT IN (
                            SELECT ID FROM (SELECT ID FROM TT_USER_PASSWORD_HISTORY WHERE USER_ID = ?
                                            ORDER BY CREATION_TIME DESC, ID DESC LIMIT ?) newest)""")
                .params(userId, userId, keep)
                .update();
    }
}
