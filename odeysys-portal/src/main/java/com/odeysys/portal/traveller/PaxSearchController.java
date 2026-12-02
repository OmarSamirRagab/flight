package com.odeysys.portal.traveller;

import com.odeysys.common.jdbc.JdbcTimes;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.settings.SystemSettingService;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.lookup.CountryNames;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /v2/pax/searchPaxByName}: saved travellers for the passenger form, filtered by passenger type at the
 * journey date. Port of legacy {@code PaxControllerV2} / {@code PaxServiceV2Impl} / {@code PaxMapper}. The search
 * term is a bound parameter (legacy concatenated it into HQL, which could return every agency's travellers).
 */
@RestController
@RequiredArgsConstructor
public class PaxSearchController {

    static final String EMAIL_ENTRY_SETTING = "PAX_EMAIL_ENTRY_STATUS";
    private static final DateTimeFormatter OUT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final JdbcClient jdbc;
    private final CountryNames countryNames;
    private final SystemSettingService settings;

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"documentType", "document", "docExpiry", "issueCountry"})
    public record Document(String documentType, String document, String docExpiry, String issueCountry) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "title", "firstName", "lastName", "fullName", "branchId", "agencyId", "gender",
            "genderCode", "nationality", "nationalityCode", "nationalityId", "nationalId", "iqama", "passport", "email",
            "phone", "dob", "age"})
    public record Passenger(int id, Integer title, String firstName, String lastName, String fullName, String branchId,
                            String agencyId, String gender, Integer genderCode, String nationality,
                            String nationalityCode, Integer nationalityId, Document nationalId, Document iqama,
                            Document passport, String email, String phone, String dob, Integer age) {
    }

    @GetMapping("/v2/pax/searchPaxByName")
    public PaginatedResponse<Passenger> search(@AuthenticationPrincipal PortalSessionUser user,
                                               @RequestParam String inputVal,
                                               @RequestParam(required = false) String journeyDate,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "10") int size,
                                               @RequestParam(defaultValue = "ADT") String passengerType) {
        LocalDate onDate;
        try {
            onDate = journeyDate == null || journeyDate.isBlank() ? LocalDate.now() : LocalDate.parse(journeyDate);
        } catch (DateTimeParseException e) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        String like = TravellerService.likePrefix(inputVal);
        String agencyFilter = user.getAgencyCode() == null ? "AGENCY_ID IS NULL" : "AGENCY_ID = ?";
        List<Object> params = new java.util.ArrayList<>(List.of(like, like, like));
        if (user.getAgencyCode() != null) {
            params.add(user.getAgencyCode());
        }
        params.add(user.getBranchCode());
        boolean showStoredEmail = settings.getValue(EMAIL_ENTRY_SETTING).map("1"::equals).orElse(false);
        Map<Integer, CountryNames.Country> countries = countryNames.all();

        List<Passenger> matches = jdbc.sql("""
                        SELECT ID, TITLE, FIRST_NAME, LAST_NAME, BRANCH_ID, AGENCY_ID, GENDER, NATIONALITY, EMAIL,
                               PHONE_CODE, PHONE, DOB, NATIONAL_ID_NUMBER, NATIONAL_ID_EXPIRY_DATE, NATIONAL_ID_ISSUE_COUNTRY,
                               IQAMA_NUMBER, IQAMA_EXPIRY_DATE, IQAMA_ISSUE_COUNTRY,
                               PASSPORT_NUMBER, PASSPORT_EXPIRY_DATE, PASSPORT_ISSUE_COUNTRY
                        FROM TT_TS_PAX
                        WHERE (CONCAT(FIRST_NAME, ' ', LAST_NAME) LIKE ? OR CONCAT(PHONE_CODE, PHONE) LIKE ? OR PHONE LIKE ?)
                          AND COMPANY_ID IS NULL AND STATUS = 1 AND """ + agencyFilter + " AND BRANCH_ID = ?")
                .params(params)
                .query((rs, i) -> {
                    java.sql.Date dob = rs.getDate(12);
                    Integer age = dob == null ? null : (int) ChronoUnit.YEARS.between(dob.toLocalDate(), onDate);
                    Integer gender = (Integer) rs.getObject(7, Integer.class);
                    Integer nationalityId = CountryNames.parseId(rs.getString(8));
                    CountryNames.Country nationality = nationalityId == null ? null : countries.get(nationalityId);
                    String phoneCode = rs.getString(10);
                    return new Passenger(rs.getInt(1), (Integer) rs.getObject(2, Integer.class), rs.getString(3),
                            rs.getString(4), rs.getString(3) + " " + rs.getString(4), rs.getString(5), rs.getString(6),
                            gender == null ? null : (gender == 1 ? "Female" : gender == 0 ? "Male" : ""), gender,
                            nationality == null ? null : nationality.name(),
                            nationality == null ? null : nationality.code(), nationalityId,
                            document("NationalId", rs.getString(13), JdbcTimes.timestamp(rs, 14), rs.getObject(15, Integer.class), countries),
                            document("IQAMA", rs.getString(16), JdbcTimes.timestamp(rs, 17), rs.getObject(18, Integer.class), countries),
                            document("Passport", rs.getString(19), JdbcTimes.timestamp(rs, 20), rs.getObject(21, Integer.class), countries),
                            showStoredEmail ? rs.getString(9) : user.getEmail(),
                            (phoneCode == null ? "" : phoneCode) + "-" + rs.getString(11),
                            dob == null ? null : dob.toLocalDate().format(OUT), age);
                })
                .list().stream()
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
                                     Map<Integer, CountryNames.Country> countries) {
        CountryNames.Country issued = country == null ? null : countries.get(country);
        return new Document(type, number, expiry == null ? null : expiry.toLocalDateTime().toLocalDate().format(OUT),
                issued == null ? null : issued.name());
    }
}
