package com.odeysys.common.user.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/** The password columns of {@code TT_USER}, read and written with JDBC. */
@Repository
@RequiredArgsConstructor
public class UserPasswordRepository {

    private final JdbcClient jdbc;

    /** Sets the hash and both modification times; returns the updated row count. */
    public int updatePassword(int userId, String passwordHash, Timestamp now) {
        return jdbc.sql("""
                        UPDATE TT_USER SET PASSWORD = ?, LAST_MOD_TIME = ?, LAST_MODIFIED_PASS_TIME = ?
                        WHERE USER_ID = ?""")
                .params(passwordHash, now, now, userId)
                .update();
    }

    public Optional<String> passwordHash(int userId) {
        return jdbc.sql("SELECT PASSWORD FROM TT_USER WHERE USER_ID = ?")
                .param(userId)
                .query(String.class)
                .optional();
    }
}
