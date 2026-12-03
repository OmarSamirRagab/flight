package com.odeysys.common.security.password;

import com.odeysys.common.security.password.repository.PasswordHistoryRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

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

    private final PasswordHistoryRepository repository;
    private final SystemSettingService settings;
    private final PasswordEncoder passwordEncoder;

    public boolean isReused(int userId, String newPassword) {
        List<String> recent = repository.recentHashes(userId, settings.getRequiredInt(HISTORY_LIMIT));
        // Legacy stopped at the first non-BCrypt row; checking every valid row is stricter and still compatible.
        return recent.stream()
                .filter(hash -> hash != null && BCRYPT.matcher(hash).matches())
                .anyMatch(hash -> passwordEncoder.matches(newPassword, hash));
    }

    /** Records the new password and keeps only the newest {@code limit} rows. */
    public void record(int userId, String newPassword) {
        repository.insert(userId, passwordEncoder.encode(newPassword));
        repository.keepNewest(userId, settings.getRequiredInt(HISTORY_LIMIT));
    }
}
