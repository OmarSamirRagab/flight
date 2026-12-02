package com.odeysys.common.security.password;

import com.odeysys.common.settings.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Recent passwords ({@code TT_USER_PASSWORD_HISTORY}); a user may not reuse the last
 * {@code TT_TS_SETTINGS.USER_PASSWORD_HISTORY_LIMIT} passwords. Port of legacy {@code PasswordHistoryService}.
 */
@Service
@RequiredArgsConstructor
public class PasswordHistoryService {

    static final String HISTORY_LIMIT = "USER_PASSWORD_HISTORY_LIMIT";
    private static final Pattern BCRYPT = Pattern.compile("^\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

    private final JdbcClient jdbc;
    private final SystemSettingService settings;
    private final PasswordEncoder passwordEncoder;

    public boolean isReused(int userId, String newPassword) {
        List<String> recent = jdbc.sql("""
                        SELECT PASSWORD_HASH FROM TT_USER_PASSWORD_HISTORY
                        WHERE USER_ID = ? ORDER BY CREATION_TIME DESC LIMIT ?""")
                .params(userId, settings.getRequiredInt(HISTORY_LIMIT))
                .query(String.class)
                .list();
        // Legacy stopped at the first non-BCrypt row; checking every valid row is stricter and still compatible.
        return recent.stream()
                .filter(hash -> hash != null && BCRYPT.matcher(hash).matches())
                .anyMatch(hash -> passwordEncoder.matches(newPassword, hash));
    }

    /** Records the new password and keeps only the newest {@code limit} rows. */
    public void record(int userId, String newPassword) {
        jdbc.sql("INSERT INTO TT_USER_PASSWORD_HISTORY (USER_ID, PASSWORD_HASH, CREATION_TIME) VALUES (?, ?, ?)")
                .params(userId, passwordEncoder.encode(newPassword), Timestamp.valueOf(LocalDateTime.now()))
                .update();
        // MySQL cannot LIMIT inside IN (subquery) directly; the derived table works around it.
        jdbc.sql("""
                        DELETE FROM TT_USER_PASSWORD_HISTORY
                        WHERE USER_ID = ? AND ID NOT IN (
                            SELECT ID FROM (SELECT ID FROM TT_USER_PASSWORD_HISTORY WHERE USER_ID = ?
                                            ORDER BY CREATION_TIME DESC, ID DESC LIMIT ?) newest)""")
                .params(userId, userId, settings.getRequiredInt(HISTORY_LIMIT))
                .update();
    }
}
