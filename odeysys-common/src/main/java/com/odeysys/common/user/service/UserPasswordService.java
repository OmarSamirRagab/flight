package com.odeysys.common.user.service;

import com.odeysys.common.security.password.PasswordHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * Stores a new password. Changing {@code LAST_MODIFIED_PASS_TIME} ends every other session of the user (the session
 * check compares it with the value seen at login), as in legacy.
 */
@Service
@RequiredArgsConstructor
public class UserPasswordService {

    private final JdbcClient jdbc;
    private final PasswordEncoder passwordEncoder;
    private final PasswordHistoryService history;

    @Transactional
    public boolean changePassword(int userId, String newPassword) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int updated = jdbc.sql("""
                        UPDATE TT_USER SET PASSWORD = ?, LAST_MOD_TIME = ?, LAST_MODIFIED_PASS_TIME = ?
                        WHERE USER_ID = ?""")
                .params(passwordEncoder.encode(newPassword), now, now, userId)
                .update();
        if (updated > 0) {
            history.record(userId, newPassword);
        }
        return updated > 0;
    }

    /** The stored BCrypt hash, or null for an unknown user. */
    public String currentHash(int userId) {
        return jdbc.sql("SELECT PASSWORD FROM TT_USER WHERE USER_ID = ?")
                .param(userId)
                .query(String.class)
                .optional().orElse(null);
    }
}
