package com.odeysys.portal.lookup.service;

import com.odeysys.portal.lookup.model.Country;
import com.odeysys.portal.lookup.repository.CountryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Country id → name and code, for responses that show a stored country id as text. */
@Service
@RequiredArgsConstructor
public class CountryNames {

    private final CountryRepository repository;

    /** All countries (any status: stored ids may point to a country that was deactivated later). */
    public Map<Integer, Country> all() {
        return repository.findAll();
    }

    /** {@code "12"} → 12; null for anything not numeric (legacy stored the id as text). */
    public static Integer parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
