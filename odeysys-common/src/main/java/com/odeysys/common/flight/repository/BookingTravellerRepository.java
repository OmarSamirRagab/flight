package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Traveller profiles ({@code TT_TS_PAX}) a booking saves, as legacy {@code FlightBookingService.checkSaveTravellerDetail}:
 * matched on e-mail and first name inside the agency and branch; plus the country lookup of the booking.
 */
@Repository
@RequiredArgsConstructor
public class BookingTravellerRepository {

    private final JdbcClient jdbc;

    /** The traveller fields a booking writes; only the document of the type used is written. */
    public record Fields(Integer title, String firstName, String lastName, Integer gender, Date dob, String email,
                         String phoneCode, String phone, String nationality, Integer documentType, String documentId,
                         Timestamp documentExpiry) {
    }

    /**
     * Legacy {@code PaxDaoImpl.paxValidation} ({@code FROM PaxModel WHERE (email)=? AND (firstName)=?} with the
     * trimmed lower-case values, plus agency (a null agency matches travellers without one) and branch), first match.
     */
    public Optional<Integer> findId(String email, String firstName, String agencyCode, String branchCode) {
        StringBuilder sql = new StringBuilder("SELECT ID FROM TT_TS_PAX WHERE EMAIL = ? AND FIRST_NAME = ?");
        List<Object> params = new ArrayList<>();
        params.add(email == null ? null : email.trim().toLowerCase());
        params.add(firstName == null ? null : firstName.trim().toLowerCase());
        if (agencyCode == null || agencyCode.isEmpty()) {
            sql.append(" AND AGENCY_ID IS NULL");
        } else {
            sql.append(" AND AGENCY_ID = ?");
            params.add(agencyCode);
        }
        if (branchCode != null && !branchCode.isEmpty()) {
            sql.append(" AND BRANCH_ID = ?");
            params.add(branchCode);
        }
        sql.append(" ORDER BY ID LIMIT 1");
        return jdbc.sql(sql.toString()).params(params).query(Integer.class).optional();
    }

    /** Next id from {@code TT_SEQUENCES} {@code PAX_UID}, the counter legacy's table generator uses. */
    public int nextPaxId() {
        Integer next = jdbc.sql("SELECT SEQUENCE_NEXT_HI_VALUE FROM TT_SEQUENCES WHERE SEQUENCE_NAME = 'PAX_UID' FOR UPDATE")
                .query(Integer.class).single();
        jdbc.sql("UPDATE TT_SEQUENCES SET SEQUENCE_NEXT_HI_VALUE = ? WHERE SEQUENCE_NAME = 'PAX_UID'")
                .param(next + 1).update();
        return next;
    }

    public void insert(int id, Fields f, String agencyCode, String branchCode, String createdBy, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_PAX
                            (ID, TITLE, FIRST_NAME, LAST_NAME, GENDER, DOB, EMAIL, PHONE_CODE, PHONE, NATIONALITY,
                             PASSPORT_NUMBER, PASSPORT_EXPIRY_DATE, IQAMA_NUMBER, IQAMA_EXPIRY_DATE, NATIONAL_ID_NUMBER,
                             NATIONAL_ID_EXPIRY_DATE, STATUS, AGENCY_ID, BRANCH_ID, CREATED_BY_AGENT_ID, CREATION_TIME,
                             LAST_UPDATION_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?)""")
                .params(id, f.title(), f.firstName(), f.lastName(), f.gender(), f.dob(), f.email(), f.phoneCode(),
                        f.phone(), f.nationality(), doc(f, 1), expiry(f, 1), doc(f, 2), expiry(f, 2), doc(f, 3),
                        expiry(f, 3), agencyCode, branchCode, createdBy, now, now)
                .update();
    }

    /** Updates the booking's fields of the traveller; documents of other types are kept. */
    public void update(int id, Fields f, String updatedBy, Timestamp now) {
        String documentColumns = switch (f.documentType() == null ? 0 : f.documentType()) {
            case 1 -> ", PASSPORT_NUMBER = ?, PASSPORT_EXPIRY_DATE = ?";
            case 2 -> ", IQAMA_NUMBER = ?, IQAMA_EXPIRY_DATE = ?";
            case 3 -> ", NATIONAL_ID_NUMBER = ?, NATIONAL_ID_EXPIRY_DATE = ?";
            default -> "";
        };
        List<Object> params = new ArrayList<>(java.util.Arrays.asList(f.title(), f.firstName(), f.lastName(),
                f.gender(), f.dob(), f.email(), f.phoneCode(), f.phone(), f.nationality(), updatedBy, now));
        if (!documentColumns.isEmpty()) {
            params.add(f.documentId());
            params.add(f.documentExpiry());
        }
        params.add(id);
        jdbc.sql("""
                        UPDATE TT_TS_PAX SET TITLE = ?, FIRST_NAME = ?, LAST_NAME = ?, GENDER = ?, DOB = ?, EMAIL = ?,
                            PHONE_CODE = ?, PHONE = ?, NATIONALITY = ?, STATUS = 1, UPDATED_BY_AGENT_ID = ?,
                            LAST_UPDATION_TIME = ?""" + documentColumns + " WHERE ID = ?")
                .params(params).update();
    }

    /** Legacy {@code getCountryByCode}: {@code TT_COUNTRY} by two- or three-letter code. */
    public Optional<Integer> findCountryId(String code) {
        if (code == null || code.isEmpty()) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT COUNTRY_ID FROM TT_COUNTRY WHERE COUNTRY_CODE = ? OR CODE3 = ? ORDER BY COUNTRY_ID LIMIT 1")
                .params(code, code).query(Integer.class).optional();
    }

    private static String doc(Fields f, int type) {
        return f.documentType() != null && f.documentType() == type ? f.documentId() : null;
    }

    private static Timestamp expiry(Fields f, int type) {
        return f.documentType() != null && f.documentType() == type ? f.documentExpiry() : null;
    }
}
