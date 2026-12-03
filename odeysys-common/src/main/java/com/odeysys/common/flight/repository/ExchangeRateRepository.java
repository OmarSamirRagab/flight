package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Exchange rates: {@code TT_CURR_ROE_CREDENTIAL} (per credential), {@code TT_CURR_ROE_RATE} (global, latest
 * {@code ROE_DATE}) and the {@code TT_CURRENCY} ids they are keyed by.
 */
@Repository
@RequiredArgsConstructor
public class ExchangeRateRepository {

    private final JdbcClient jdbc;

    public Optional<BigDecimal> credentialRate(int fromCurrencyId, int toCurrencyId, Integer credentialId) {
        return jdbc.sql("""
                        SELECT r.ROE FROM TT_CURR_ROE_CREDENTIAL r
                        WHERE r.FROM_CURRENCY_ID = ? AND r.TO_CURRENCY_ID = ? AND r.CREDENTIAL_ID = ?
                        ORDER BY r.LAST_MOD_TIME DESC LIMIT 1""")
                .params(fromCurrencyId, toCurrencyId, credentialId)
                .query(BigDecimal.class).optional();
    }

    public Optional<BigDecimal> globalRate(int fromCurrencyId, int toCurrencyId) {
        return jdbc.sql("""
                        SELECT ROE_RATE FROM TT_CURR_ROE_RATE
                        WHERE FROM_CURRENCY_ID = ? AND TO_CURRENCY_ID = ?
                        ORDER BY ROE_DATE DESC LIMIT 1""")
                .params(fromCurrencyId, toCurrencyId)
                .query(BigDecimal.class).optional();
    }

    public Optional<Integer> currencyId(String code) {
        return jdbc.sql("SELECT CURRENCY_ID FROM TT_CURRENCY WHERE CURRENCY_CODE = ? LIMIT 1")
                .param(code)
                .query(Integer.class).optional();
    }
}
