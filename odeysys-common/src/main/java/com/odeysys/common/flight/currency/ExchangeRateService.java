package com.odeysys.common.flight.currency;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Rate to convert supplier prices into the agency currency, from the same tables as legacy
 * {@code GlobalExchangeRateStrategy} ({@code TT_CURR_ROE_RATE}, latest {@code ROE_DATE}) and
 * {@code CredentialExchangeRateStrategy} ({@code TT_CURR_ROE_CREDENTIAL}, falling back to the global rate).
 * Not cached: legacy cached in Redis; one search reads a handful of rows.
 */
@Service
@RequiredArgsConstructor
public class ExchangeRateService {

    private final JdbcClient jdbc;

    /**
     * @param credentialId the credential for a per-credential rate, or {@code null} for the global rate only
     * @return empty when no rate exists (legacy dropped the offer then)
     */
    public Optional<BigDecimal> rate(String fromCurrency, String toCurrency, Integer credentialId) {
        if (fromCurrency == null || toCurrency == null) {
            return Optional.empty();
        }
        if (fromCurrency.equalsIgnoreCase(toCurrency)) {
            return Optional.of(BigDecimal.ONE);
        }
        Optional<Integer> from = currencyId(fromCurrency);
        Optional<Integer> to = currencyId(toCurrency);
        if (from.isEmpty() || to.isEmpty()) {
            return Optional.empty();
        }
        if (credentialId != null) {
            Optional<BigDecimal> perCredential = jdbc.sql("""
                            SELECT r.ROE FROM TT_CURR_ROE_CREDENTIAL r
                            WHERE r.FROM_CURRENCY_ID = ? AND r.TO_CURRENCY_ID = ? AND r.CREDENTIAL_ID = ?
                            ORDER BY r.LAST_MOD_TIME DESC LIMIT 1""")
                    .params(from.get(), to.get(), credentialId)
                    .query(BigDecimal.class).optional();
            if (perCredential.isPresent()) {
                return perCredential;
            }
        }
        return jdbc.sql("""
                        SELECT ROE_RATE FROM TT_CURR_ROE_RATE
                        WHERE FROM_CURRENCY_ID = ? AND TO_CURRENCY_ID = ?
                        ORDER BY ROE_DATE DESC LIMIT 1""")
                .params(from.get(), to.get())
                .query(BigDecimal.class).optional();
    }

    private Optional<Integer> currencyId(String code) {
        return jdbc.sql("SELECT CURRENCY_ID FROM TT_CURRENCY WHERE CURRENCY_CODE = ? LIMIT 1")
                .param(code)
                .query(Integer.class).optional();
    }
}
