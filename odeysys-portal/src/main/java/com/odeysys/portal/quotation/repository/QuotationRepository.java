package com.odeysys.portal.quotation.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Read-only SQL of the quotation endpoints: saved travellers ({@code TT_TS_PAX}) and the passengers and extras of a
 * saved quote ({@code TT_TS_QUOTATION}, {@code TT_TS_QUOTE_PASSENGERS}, {@code TT_TS_QUOTE_PASSENGER_SSR}).
 */
@Repository
@RequiredArgsConstructor
public class QuotationRepository {

    private final JdbcClient jdbc;

    public record PaxRow(String firstName, String lastName, String email, String phoneCode, String phone,
                         String nationality) {
    }

    public record QuotePassengerRow(int passengerSeq, String title, String firstName, String lastName, String dob,
                                    String emailId, String mobileNo, String passportNo, String passportExpiry,
                                    String nationality, Integer travellerId, String assignedTo) {
    }

    public record QuoteSsrRow(int passengerSeq, Integer segmentNo, String origin, String destination, String ssrCode,
                              Integer ssrType, Double ssrAmount, String description) {
    }

    public record PaxDocuments(String iqamaNumber, String nationalIdNumber) {
    }

    /**
     * Active travellers of the agency branch (no agency: travellers without one), legacy {@code PaxDaoV2.searchPaxList}.
     * {@code keyword} filters by first name containing it, case-insensitive, when not null.
     */
    public List<PaxRow> findActivePax(String agencyCode, String branchCode, String keyword) {
        StringBuilder sql = new StringBuilder("""
                SELECT FIRST_NAME, LAST_NAME, EMAIL, PHONE_CODE, PHONE, NATIONALITY FROM TT_TS_PAX
                WHERE STATUS = 1""");
        List<Object> params = new ArrayList<>();
        if (agencyCode != null && !agencyCode.isEmpty()) {
            sql.append(" AND AGENCY_ID = ?");
            params.add(agencyCode);
        } else {
            sql.append(" AND AGENCY_ID IS NULL");
        }
        if (branchCode != null && !branchCode.isEmpty()) {
            sql.append(" AND BRANCH_ID = ?");
            params.add(branchCode);
        }
        if (keyword != null) {
            sql.append(" AND LOWER(FIRST_NAME) LIKE ?");
            params.add("%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%");
        }
        sql.append(" ORDER BY ID");
        return jdbc.sql(sql.toString()).params(params)
                .query((rs, i) -> new PaxRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6)))
                .list();
    }

    /** Whether the agency branch has a traveller with this e-mail and first name (both trimmed, lower-cased). */
    public boolean paxExists(String email, String firstName, String agencyCode, String branchCode) {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM TT_TS_PAX WHERE LOWER(TRIM(EMAIL)) = ? AND LOWER(TRIM(FIRST_NAME)) = ?");
        List<Object> params = new ArrayList<>(List.of(email, firstName));
        if (agencyCode != null && !agencyCode.isEmpty()) {
            sql.append(" AND AGENCY_ID = ?");
            params.add(agencyCode);
        } else {
            sql.append(" AND AGENCY_ID IS NULL");
        }
        if (branchCode != null && !branchCode.isEmpty()) {
            sql.append(" AND BRANCH_ID = ?");
            params.add(branchCode);
        }
        return jdbc.sql(sql.toString()).params(params).query(Long.class).single() > 0;
    }

    /** Whether the quote exists and belongs to the agency ({@code TT_TS_QUOTATION.AGENCY_ID}). */
    public boolean quoteBelongsTo(String quotationId, String agencyId) {
        if (agencyId == null) {
            return false;
        }
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_QUOTATION WHERE QUOTATION_ID = ? AND AGENCY_ID = ?")
                .params(quotationId, agencyId).query(Long.class).single() > 0;
    }

    public List<QuotePassengerRow> findQuotePassengers(String quotationId) {
        return jdbc.sql("""
                        SELECT PASSENGER_SEQ, TITLE, FIRST_NAME, LAST_NAME, DOB, EMAIL_ID, MOBILE_NO, PASSPORT_NO,
                               PASSPORT_EXPIRY, NATIONALITY, TRAVELLER_ID, ASSIGN_TO
                        FROM TT_TS_QUOTE_PASSENGERS WHERE QUOTATION_ID = ? ORDER BY QUOTATION_PASSENGER_ID""")
                .param(quotationId)
                .query((rs, i) -> new QuotePassengerRow(rs.getInt(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
                        rs.getString(9), rs.getString(10), rs.getObject(11, Integer.class), rs.getString(12)))
                .list();
    }

    public List<QuoteSsrRow> findQuoteSsrs(String quotationId) {
        return jdbc.sql("""
                        SELECT PASSENGER_SEQ, SEGMENT_NO, ORIGIN, DESTINATION, SSR_CODE, SSR_TYPE, SSR_AMOUNT, DESCRIPTION
                        FROM TT_TS_QUOTE_PASSENGER_SSR WHERE QUOTATION_ID = ? ORDER BY SSR_ID""")
                .param(quotationId)
                .query((rs, i) -> {
                    double amount = rs.getDouble(7);
                    Double ssrAmount = rs.wasNull() ? null : amount;
                    return new QuoteSsrRow(rs.getInt(1), rs.getObject(2, Integer.class), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getObject(6, Integer.class), ssrAmount,
                            rs.getString(8));
                })
                .list();
    }

    /** Iqama and national id numbers of a traveller, empty when there is none with this id. */
    public Optional<PaxDocuments> findPaxDocuments(int travellerId) {
        return jdbc.sql("SELECT IQAMA_NUMBER, NATIONAL_ID_NUMBER FROM TT_TS_PAX WHERE ID = ?")
                .param(travellerId)
                .query((rs, i) -> new PaxDocuments(rs.getString(1), rs.getString(2)))
                .optional();
    }

    /**
     * The branch's sender e-mail ({@code TT_ORGANIZATION.BRANCH_EMAIL}): empty when the organization does not exist,
     * an empty inner value when it has no e-mail.
     */
    public Optional<Optional<String>> findBranchEmail(String organizationId) {
        return jdbc.sql("SELECT BRANCH_EMAIL FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ?")
                .param(organizationId)
                .query((rs, i) -> Optional.ofNullable(rs.getString(1)))
                .list().stream().findFirst();
    }

    /** Brand name of a brand id ({@code TT_ENUM_VALUES} type {@code BRAND_TYPE}), legacy {@code BRAND_NAME_FROM_BRANCH}. */
    public Optional<String> findBrandName(String brandId) {
        if (brandId == null) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT VALUE FROM TT_ENUM_VALUES WHERE TYPE_NAME = 'BRAND_TYPE' AND INT_CODE = ?")
                .param(brandId)
                .query((rs, i) -> Optional.ofNullable(rs.getString(1)))
                .list().stream().findFirst().flatMap(name -> name);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
