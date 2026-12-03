package com.odeysys.common.flight.service;

import com.odeysys.common.flight.repository.ExchangeRateRepository;
import lombok.RequiredArgsConstructor;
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

    private final ExchangeRateRepository repository;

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
            Optional<BigDecimal> perCredential = repository.credentialRate(from.get(), to.get(), credentialId);
            if (perCredential.isPresent()) {
                return perCredential;
            }
        }
        return repository.globalRate(from.get(), to.get());
    }

    private Optional<Integer> currencyId(String code) {
        return repository.currencyId(code);
    }
}
