package com.odeysys.common.user.service;

import com.odeysys.common.security.password.PasswordHistoryService;
import com.odeysys.common.user.repository.UserPasswordRepository;
import lombok.RequiredArgsConstructor;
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

    private final UserPasswordRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordHistoryService history;

    @Transactional
    public boolean changePassword(int userId, String newPassword) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int updated = repository.updatePassword(userId, passwordEncoder.encode(newPassword), now);
        if (updated > 0) {
            history.record(userId, newPassword);
        }
        return updated > 0;
    }

    /** The stored BCrypt hash, or null for an unknown user. */
    public String currentHash(int userId) {
        return repository.passwordHash(userId).orElse(null);
    }
}
