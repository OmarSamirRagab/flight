package com.odeysys.portal.traveller.service;

import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.lookup.model.Country;
import com.odeysys.portal.lookup.service.CountryNames;
import com.odeysys.portal.traveller.dto.Document;
import com.odeysys.portal.traveller.dto.Passenger;
import com.odeysys.portal.traveller.repository.TravellerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Saved travellers for the passenger form, filtered by passenger type at the journey date. Port of legacy
 * {@code PaxControllerV2} / {@code PaxServiceV2Impl} / {@code PaxMapper}. The search term is a bound parameter
 * (legacy concatenated it into HQL, which could return every agency's travellers).
 */
@Service
@RequiredArgsConstructor
public class PaxSearchService {

    static final String EMAIL_ENTRY_SETTING = "PAX_EMAIL_ENTRY_STATUS";
    private static final DateTimeFormatter OUT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final TravellerRepository repository;
    private final CountryNames countryNames;
    private final SystemSettingService settings;

    /** {@code GET /v2/pax/searchPaxByName}. */
    public PaginatedResponse<Passenger> search(PortalSessionUser user, String inputVal, String journeyDate, int page,
                                               int size, String passengerType) {
        LocalDate onDate;
        try {
            onDate = journeyDate == null || journeyDate.isBlank() ? LocalDate.now() : LocalDate.parse(journeyDate);
        } catch (DateTimeParseException e) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        boolean showStoredEmail = settings.getValue(EMAIL_ENTRY_SETTING).map("1"::equals).orElse(false);
        Map<Integer, Country> countries = countryNames.all();

        List<Passenger> matches = repository.searchActivePax(inputVal, user.getAgencyCode(), user.getBranchCode())
                .stream()
                .map(row -> {
                    java.sql.Date dob = row.dob();
                    Integer age = dob == null ? null : (int) ChronoUnit.YEARS.between(dob.toLocalDate(), onDate);
                    Integer gender = row.gender();
                    Integer nationalityId = CountryNames.parseId(row.nationality());
                    Country nationality = nationalityId == null ? null : countries.get(nationalityId);
                    String phoneCode = row.phoneCode();
                    return new Passenger(row.id(), row.title(), row.firstName(),
                            row.lastName(), row.firstName() + " " + row.lastName(), row.branchId(), row.agencyId(),
                            gender == null ? null : (gender == 1 ? "Female" : gender == 0 ? "Male" : ""), gender,
                            nationality == null ? null : nationality.name(),
                            nationality == null ? null : nationality.code(), nationalityId,
                            document("NationalId", row.nationalIdNumber(), row.nationalIdExpiry(), row.nationalIdCountry(), countries),
                            document("IQAMA", row.iqamaNumber(), row.iqamaExpiry(), row.iqamaCountry(), countries),
                            document("Passport", row.passportNumber(), row.passportExpiry(), row.passportCountry(), countries),
                            showStoredEmail ? row.email() : user.getEmail(),
                            (phoneCode == null ? "" : phoneCode) + "-" + row.phone(),
                            dob == null ? null : dob.toLocalDate().format(OUT), age);
                })
                .filter(p -> p.age() != null && passengerType.equals(typeOf(p.age())))
                .toList();

        int from = Math.min(Math.max(page - 1, 0) * size, matches.size());
        int to = size > 0 ? Math.min(from + size, matches.size()) : matches.size();
        return new PaginatedResponse<>(matches.subList(from, to), matches.size());
    }

    /** Under 2 infant, 2 to 12 child, otherwise adult (legacy {@code filterPassengerType}). */
    private static String typeOf(int age) {
        if (age < 2) {
            return "INF";
        }
        return age <= 12 ? "CHD" : "ADT";
    }

    private static Document document(String type, String number, Timestamp expiry, Integer country,
                                     Map<Integer, Country> countries) {
        Country issued = country == null ? null : countries.get(country);
        return new Document(type, number, expiry == null ? null : expiry.toLocalDateTime().toLocalDate().format(OUT),
                issued == null ? null : issued.name());
    }
}
