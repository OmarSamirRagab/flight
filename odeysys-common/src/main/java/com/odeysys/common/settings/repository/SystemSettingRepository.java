package com.odeysys.common.settings.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** {@code TT_TS_SETTINGS} rows (ACTION_KEY -> ACTION_VALUE). */
@Repository
@RequiredArgsConstructor
public class SystemSettingRepository {

    private final JdbcClient jdbcClient;

    /** The first value of the key, if any. */
    public Optional<String> findValue(String actionKey) {
        return jdbcClient.sql("SELECT ACTION_VALUE FROM TT_TS_SETTINGS WHERE ACTION_KEY = ?")
                .param(actionKey)
                .query(String.class)
                .list().stream().findFirst();
    }
}
