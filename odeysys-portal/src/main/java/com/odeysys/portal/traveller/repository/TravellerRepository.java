package com.odeysys.portal.traveller.repository;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.portal.lookup.model.Country;
import com.odeysys.portal.lookup.service.CountryNames;
import com.odeysys.portal.traveller.dto.IqamaDetails;
import com.odeysys.portal.traveller.dto.NationalIdDetails;
import com.odeysys.portal.traveller.dto.PassportDetails;
import com.odeysys.portal.traveller.dto.PersonalDetails;
import com.odeysys.portal.traveller.dto.TravellerDetails;
import com.odeysys.portal.traveller.dto.TravellerRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** SQL of the saved travellers of an agency branch ({@code TT_TS_PAX}, {@code TT_TS_PAX_DOCUMENT}). */
@Repository
@RequiredArgsConstructor
public class TravellerRepository {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcClient jdbc;

    /** The stored columns of a traveller, as written by create and update. */
    public record Fields(Integer title, String firstName, String lastName, Integer gender, Date dob, String email,
                         String phoneCode, String phone, String nationality, String phoneCode1, String phone1,
                         String address, String passportNumber, Integer passportCountry, Timestamp passportExpiry,
                         String iqamaNumber, Timestamp iqamaExpiry, Integer iqamaCountry, String nationalIdNumber,
                         Timestamp nationalIdExpiry, Integer nationalIdCountry) {
    }

    /** One row of the passenger-form search ({@code GET /v2/pax/searchPaxByName}). */
    public record PaxRow(int id, Integer title, String firstName, String lastName, String branchId, String agencyId,
                         Integer gender, String nationality, String email, String phoneCode, String phone, Date dob,
                         String nationalIdNumber, Timestamp nationalIdExpiry, Integer nationalIdCountry,
                         String iqamaNumber, Timestamp iqamaExpiry, Integer iqamaCountry,
                         String passportNumber, Timestamp passportExpiry, Integer passportCountry) {
    }

    // ---------------------------------------------------------------- list

    /** The WHERE clause of the list and its parameters. */
    private record Filter(String where, List<Object> params) {
    }

    private static Filter filter(String agencyCode, String branchCode, Integer id, String name, String email,
                                 String phoneNo, Integer countryId, int status) {
        StringBuilder where = new StringBuilder(" WHERE AGENCY_ID = ? AND BRANCH_ID = ? AND COMPANY_ID IS NULL");
        List<Object> params = new ArrayList<>(List.of(agencyCode, branchCode));
        if (id != null) {
            where.append(" AND ID = ?");
            params.add(id);
        }
        if (name != null && !name.isBlank()) {
            where.append(" AND FIRST_NAME LIKE ?");
            params.add(likePrefix(name));
        }
        if (email != null && !email.isBlank()) {
            where.append(" AND LOWER(EMAIL) = ?");
            params.add(email.toLowerCase(Locale.ROOT));
        }
        if (phoneNo != null) {
            String[] parts = phoneNo.split("-");
            if (parts.length == 2) {
                where.append(" AND PHONE_CODE LIKE ? AND PHONE LIKE ?");
                params.add(likePrefix(parts[0]));
                params.add(likePrefix(parts[1]));
            }
        }
        if (countryId != null) {
            where.append(" AND NATIONALITY = ?");
            params.add(String.valueOf(countryId));
        }
        if (status != -1) {
            where.append(" AND STATUS = ?");
            params.add(status);
        }
        return new Filter(where.toString(), params);
    }

    /** {@code status} -1 = any status. */
    public Long countTravellers(String agencyCode, String branchCode, Integer id, String name, String email,
                                String phoneNo, Integer countryId, int status) {
        Filter filter = filter(agencyCode, branchCode, id, name, email, phoneNo, countryId, status);
        return jdbc.sql("SELECT COUNT(DISTINCT ID) FROM TT_TS_PAX" + filter.where()).params(filter.params())
                .query(Long.class).single();
    }

    /** One page of {@link #countTravellers}; all rows when {@code size} is missing or not positive. */
    public List<TravellerRow> findTravellers(String agencyCode, String branchCode, Integer id, String name,
                                             String email, String phoneNo, Integer countryId, int status,
                                             Integer page, Integer size, Map<Integer, Country> countries) {
        Filter filter = filter(agencyCode, branchCode, id, name, email, phoneNo, countryId, status);
        String sql = "SELECT ID, FIRST_NAME, PHONE_CODE, PHONE, EMAIL, NATIONALITY, STATUS FROM TT_TS_PAX"
                + filter.where() + " ORDER BY ID DESC";
        List<Object> pageParams = new ArrayList<>(filter.params());
        if (size != null && size > 0) {
            int pageNo = page == null || page < 1 ? 1 : page;
            sql += " LIMIT ?, ?";
            pageParams.add((pageNo - 1) * size);
            pageParams.add(size);
        }
        return jdbc.sql(sql).params(pageParams)
                .query((rs, i) -> {
                    Integer nationality = CountryNames.parseId(rs.getString(6));
                    Country country = nationality == null ? null : countries.get(nationality);
                    return new TravellerRow(rs.getInt(1), rs.getString(2), phone(rs.getString(3), rs.getString(4)),
                            rs.getString(5), country == null ? null : country.name(),
                            (Integer) rs.getObject(7, Integer.class));
                })
                .list();
    }

    // ---------------------------------------------------------------- read

    public Optional<String> findAgencyId(int id) {
        return jdbc.sql("SELECT AGENCY_ID FROM TT_TS_PAX WHERE ID = ?").param(id)
                .query(String.class).optional();
    }

    /** {@code [DOCUMENT_TYPE, PATH]} of the traveller's documents, in sequence order. */
    public List<Object[]> findDocuments(int paxId) {
        return jdbc.sql("SELECT DOCUMENT_TYPE, PATH FROM TT_TS_PAX_DOCUMENT WHERE PAX_ID = ? ORDER BY SEQUENCE")
                .param(paxId).query((rs, i) -> new Object[]{rs.getString(1), rs.getString(2)}).list();
    }

    /** The traveller; {@code doc} and {@code img} are the stored document and photo paths. */
    public TravellerDetails findDetails(int id, String doc, String img) {
        return jdbc.sql("""
                        SELECT TITLE, FIRST_NAME, LAST_NAME, DOB, EMAIL, NATIONALITY, GENDER, PHONE_CODE, PHONE, PHONE_CODE1,
                               PHONE1, ADDRESS, PASSPORT_NUMBER, PASSPORT_EXPIRY_DATE, PASSPORT_ISSUE_COUNTRY,
                               IQAMA_NUMBER, IQAMA_EXPIRY_DATE, IQAMA_ISSUE_COUNTRY,
                               NATIONAL_ID_NUMBER, NATIONAL_ID_EXPIRY_DATE, NATIONAL_ID_ISSUE_COUNTRY
                        FROM TT_TS_PAX WHERE ID = ?""")
                .param(id)
                .query((rs, i) -> new TravellerDetails(
                        new PersonalDetails(integer(rs, 1), rs.getString(2), rs.getString(3), format(rs.getDate(4)),
                                rs.getString(5), CountryNames.parseId(rs.getString(6)), integer(rs, 7),
                                phone(rs.getString(8), rs.getString(9)), phone(rs.getString(10), rs.getString(11)),
                                rs.getString(12), doc, img),
                        new PassportDetails(rs.getString(13), format(JdbcTimes.timestamp(rs, 14)), integer(rs, 15)),
                        new IqamaDetails(rs.getString(16), format(JdbcTimes.timestamp(rs, 17)), integer(rs, 18)),
                        new NationalIdDetails(rs.getString(19), format(JdbcTimes.timestamp(rs, 20)), integer(rs, 21))))
                .single();
    }

    /** Travellers of the branch with this e-mail and first name (both already trimmed and lower-cased). */
    public Integer countByEmailAndName(String email, String name, String agencyCode, String branchCode,
                                       int exceptId) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_PAX
                        WHERE LOWER(TRIM(EMAIL)) = ? AND LOWER(TRIM(FIRST_NAME)) = ? AND AGENCY_ID = ? AND BRANCH_ID = ?
                          AND ID <> ?""")
                .params(email, name, agencyCode, branchCode, exceptId)
                .query(Integer.class).single();
    }

    // ---------------------------------------------------------------- write

    public void insert(int id, Fields fields, String agencyCode, String branchCode, String createdBy, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_PAX
                            (ID, TITLE, FIRST_NAME, LAST_NAME, GENDER, DOB, EMAIL, PHONE_CODE, PHONE, NATIONALITY,
                             PHONE_CODE1, PHONE1, ADDRESS, PASSPORT_NUMBER, PASSPORT_ISSUE_COUNTRY, PASSPORT_EXPIRY_DATE,
                             IQAMA_NUMBER, IQAMA_EXPIRY_DATE, IQAMA_ISSUE_COUNTRY, NATIONAL_ID_NUMBER,
                             NATIONAL_ID_EXPIRY_DATE, NATIONAL_ID_ISSUE_COUNTRY, STATUS, AGENCY_ID, BRANCH_ID,
                             CREATED_BY_AGENT_ID, CREATION_TIME, LAST_UPDATION_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?)""")
                .params(id, fields.title(), fields.firstName(), fields.lastName(), fields.gender(), fields.dob(),
                        fields.email(), fields.phoneCode(), fields.phone(), fields.nationality(), fields.phoneCode1(),
                        fields.phone1(), fields.address(), fields.passportNumber(), fields.passportCountry(),
                        fields.passportExpiry(), fields.iqamaNumber(), fields.iqamaExpiry(), fields.iqamaCountry(),
                        fields.nationalIdNumber(), fields.nationalIdExpiry(), fields.nationalIdCountry(),
                        agencyCode, branchCode, createdBy, now, now)
                .update();
    }

    public void update(Fields fields, String updatedBy, Timestamp now, int id, String agencyCode) {
        jdbc.sql("""
                        UPDATE TT_TS_PAX SET TITLE = ?, FIRST_NAME = ?, LAST_NAME = ?, GENDER = ?, DOB = ?, EMAIL = ?,
                            PHONE_CODE = ?, PHONE = ?, NATIONALITY = ?, PHONE_CODE1 = ?, PHONE1 = ?, ADDRESS = ?,
                            PASSPORT_NUMBER = ?, PASSPORT_ISSUE_COUNTRY = ?, PASSPORT_EXPIRY_DATE = ?,
                            IQAMA_NUMBER = ?, IQAMA_EXPIRY_DATE = ?, IQAMA_ISSUE_COUNTRY = ?,
                            NATIONAL_ID_NUMBER = ?, NATIONAL_ID_EXPIRY_DATE = ?, NATIONAL_ID_ISSUE_COUNTRY = ?,
                            UPDATED_BY_AGENT_ID = ?, LAST_UPDATION_TIME = ?
                        WHERE ID = ? AND AGENCY_ID = ?""")
                .params(fields.title(), fields.firstName(), fields.lastName(), fields.gender(), fields.dob(),
                        fields.email(), fields.phoneCode(), fields.phone(), fields.nationality(), fields.phoneCode1(),
                        fields.phone1(), fields.address(), fields.passportNumber(), fields.passportCountry(),
                        fields.passportExpiry(), fields.iqamaNumber(), fields.iqamaExpiry(), fields.iqamaCountry(),
                        fields.nationalIdNumber(), fields.nationalIdExpiry(), fields.nationalIdCountry(),
                        updatedBy, now, id, agencyCode)
                .update();
    }

    public void deleteDocuments(int paxId) {
        jdbc.sql("DELETE FROM TT_TS_PAX_DOCUMENT WHERE PAX_ID = ?").param(paxId).update();
    }

    /** The traveller's status (may be null); empty when the id is not a traveller of the agency. */
    public Optional<Integer> findStatus(int id, String agencyCode) {
        return jdbc.sql("SELECT STATUS FROM TT_TS_PAX WHERE ID = ? AND AGENCY_ID = ?")
                .params(id, agencyCode)
                .query((rs, i) -> (Integer) rs.getObject(1, Integer.class))
                .optional();
    }

    public void updateStatus(int status, Timestamp now, String updatedBy, int id, String agencyCode) {
        jdbc.sql("""
                        UPDATE TT_TS_PAX SET STATUS = ?, LAST_UPDATION_TIME = ?, UPDATED_BY_AGENT_ID = ?
                        WHERE ID = ? AND AGENCY_ID = ?""")
                .params(status, now, updatedBy, id, agencyCode)
                .update();
    }

    public void insertDocument(int paxId, int sequence, String name, String documentType, String description,
                               String path, Integer userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_PAX_DOCUMENT
                            (PAX_ID, SEQUENCE, NAME, DOCUMENT_TYPE, DESCRIPTION, PATH, CREATED_BY, CREATION_TIME,
                             LAST_UPDATED_BY, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(paxId, sequence, name, documentType, description, path, userId, now, userId, now)
                .update();
    }

    /**
     * Next traveller id from {@code TT_SEQUENCES} ({@code PAX_UID}), exactly as legacy Hibernate's table generator:
     * the stored value is used and then incremented. Legacy and this app must take ids from the same counter.
     */
    public int nextPaxId() {
        Integer next = jdbc.sql("SELECT SEQUENCE_NEXT_HI_VALUE FROM TT_SEQUENCES WHERE SEQUENCE_NAME = 'PAX_UID' FOR UPDATE")
                .query(Integer.class).single();
        jdbc.sql("UPDATE TT_SEQUENCES SET SEQUENCE_NEXT_HI_VALUE = ? WHERE SEQUENCE_NAME = 'PAX_UID'")
                .param(next + 1).update();
        return next;
    }

    // ---------------------------------------------------------------- passenger-form search

    /**
     * Active travellers of the agency branch whose full name or phone starts with {@code inputVal} (bound, LIKE
     * wildcards escaped); a null agency code matches travellers without an agency.
     */
    public List<PaxRow> searchActivePax(String inputVal, String agencyCode, String branchCode) {
        String like = likePrefix(inputVal);
        String agencyFilter = agencyCode == null ? "AGENCY_ID IS NULL" : "AGENCY_ID = ?";
        List<Object> params = new ArrayList<>(List.of(like, like, like));
        if (agencyCode != null) {
            params.add(agencyCode);
        }
        params.add(branchCode);
        return jdbc.sql("""
                        SELECT ID, TITLE, FIRST_NAME, LAST_NAME, BRANCH_ID, AGENCY_ID, GENDER, NATIONALITY, EMAIL,
                               PHONE_CODE, PHONE, DOB, NATIONAL_ID_NUMBER, NATIONAL_ID_EXPIRY_DATE, NATIONAL_ID_ISSUE_COUNTRY,
                               IQAMA_NUMBER, IQAMA_EXPIRY_DATE, IQAMA_ISSUE_COUNTRY,
                               PASSPORT_NUMBER, PASSPORT_EXPIRY_DATE, PASSPORT_ISSUE_COUNTRY
                        FROM TT_TS_PAX
                        WHERE (CONCAT(FIRST_NAME, ' ', LAST_NAME) LIKE ? OR CONCAT(PHONE_CODE, PHONE) LIKE ? OR PHONE LIKE ?)
                          AND COMPANY_ID IS NULL AND STATUS = 1 AND\s""" + agencyFilter + " AND BRANCH_ID = ?")
                .params(params)
                .query((rs, i) -> new PaxRow(rs.getInt(1), (Integer) rs.getObject(2, Integer.class),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                        (Integer) rs.getObject(7, Integer.class), rs.getString(8), rs.getString(9), rs.getString(10),
                        rs.getString(11), rs.getDate(12),
                        rs.getString(13), JdbcTimes.timestamp(rs, 14), rs.getObject(15, Integer.class),
                        rs.getString(16), JdbcTimes.timestamp(rs, 17), rs.getObject(18, Integer.class),
                        rs.getString(19), JdbcTimes.timestamp(rs, 20), rs.getObject(21, Integer.class)))
                .list();
    }

    // ---------------------------------------------------------------- helpers

    private static String phone(String code, String number) {
        return code == null || number == null ? null : code + "-" + number;
    }

    private static String format(java.util.Date date) {
        if (date == null) {
            return null;
        }
        LocalDate local = date instanceof Date sqlDate ? sqlDate.toLocalDate()
                : ((Timestamp) date).toLocalDateTime().toLocalDate();
        return local.format(DATE);
    }

    private static Integer integer(ResultSet rs, int column) throws SQLException {
        return (Integer) rs.getObject(column, Integer.class);
    }

    /** {@code value%} with LIKE wildcards in the value escaped. */
    static String likePrefix(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
