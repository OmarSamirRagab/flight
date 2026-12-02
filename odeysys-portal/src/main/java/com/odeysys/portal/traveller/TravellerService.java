package com.odeysys.portal.traveller;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.session.AgentRoles;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.file.AttachmentStore;
import com.odeysys.portal.lookup.CountryNames;
import com.odeysys.portal.traveller.TravellerDtos.IqamaDetails;
import com.odeysys.portal.traveller.TravellerDtos.NationalIdDetails;
import com.odeysys.portal.traveller.TravellerDtos.PassportDetails;
import com.odeysys.portal.traveller.TravellerDtos.PersonalDetails;
import com.odeysys.portal.traveller.TravellerDtos.TravellerDetails;
import com.odeysys.portal.traveller.TravellerDtos.TravellerRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Saved travellers of an agency branch ({@code TT_TS_PAX}). Port of legacy {@code TravellerDetailsAppServiceImpl} /
 * {@code PaxService}. Fixed against legacy: filters are bound parameters (legacy concatenated them into HQL, which let
 * a search return every agency's travellers), every id is checked against the caller's agency (legacy let anyone
 * change any traveller's status), an update keeps the creation data, branch and preferences instead of wiping them,
 * and missing parts of the body give 400 instead of a server error.
 */
@Service
@RequiredArgsConstructor
public class TravellerService {

    static final String INVALID_INPUT = "One or more parameters are invalid or missing.";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcClient jdbc;
    private final CountryNames countryNames;
    private final AttachmentStore attachments;

    // ---------------------------------------------------------------- list

    public PaginatedResponse<TravellerRow> list(PortalSessionUser user, Integer id, String name, String email,
                                                String phoneNo, Integer countryId, Integer page, Integer size,
                                                int status) {
        StringBuilder where = new StringBuilder(" WHERE AGENCY_ID = ? AND BRANCH_ID = ? AND COMPANY_ID IS NULL");
        List<Object> params = new ArrayList<>(List.of(user.getAgencyCode(), user.getBranchCode()));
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
        Long total = jdbc.sql("SELECT COUNT(DISTINCT ID) FROM TT_TS_PAX" + where).params(params)
                .query(Long.class).single();
        String sql = "SELECT ID, FIRST_NAME, PHONE_CODE, PHONE, EMAIL, NATIONALITY, STATUS FROM TT_TS_PAX" + where
                + " ORDER BY ID DESC";
        List<Object> pageParams = new ArrayList<>(params);
        if (size != null && size > 0) {
            int pageNo = page == null || page < 1 ? 1 : page;
            sql += " LIMIT ?, ?";
            pageParams.add((pageNo - 1) * size);
            pageParams.add(size);
        }
        Map<Integer, CountryNames.Country> countries = countryNames.all();
        List<TravellerRow> rows = jdbc.sql(sql).params(pageParams)
                .query((rs, i) -> {
                    Integer nationality = CountryNames.parseId(rs.getString(6));
                    CountryNames.Country country = nationality == null ? null : countries.get(nationality);
                    return new TravellerRow(rs.getInt(1), rs.getString(2), phone(rs.getString(3), rs.getString(4)),
                            rs.getString(5), country == null ? null : country.name(),
                            (Integer) rs.getObject(7, Integer.class));
                })
                .list();
        return new PaginatedResponse<>(rows, total == null ? 0 : total);
    }

    // ---------------------------------------------------------------- read

    public TravellerDetails get(PortalSessionUser user, int id) {
        String agencyId = jdbc.sql("SELECT AGENCY_ID FROM TT_TS_PAX WHERE ID = ?").param(id)
                .query(String.class).optional()
                .orElseThrow(() -> new BadRequestException(INVALID_INPUT));
        if (!user.getAgencyCode().equals(agencyId)) {
            throw new LegacyErrorModelException(401, AgentRoles.ACCESS_DENIED);
        }
        record Docs(String doc, String img) {
        }
        List<Object[]> docRows = jdbc.sql("SELECT DOCUMENT_TYPE, PATH FROM TT_TS_PAX_DOCUMENT WHERE PAX_ID = ? ORDER BY SEQUENCE")
                .param(id).query((rs, i) -> new Object[]{rs.getString(1), rs.getString(2)}).list();
        String doc = docRows.stream().filter(r -> "0".equals(r[0])).map(r -> (String) r[1]).findFirst().orElse(null);
        String img = docRows.stream().filter(r -> "1".equals(r[0])).map(r -> (String) r[1]).findFirst().orElse(null);
        Docs docs = new Docs(doc, img);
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
                                rs.getString(12), docs.doc(), docs.img()),
                        new PassportDetails(rs.getString(13), format(JdbcTimes.timestamp(rs, 14)), integer(rs, 15)),
                        new IqamaDetails(rs.getString(16), format(JdbcTimes.timestamp(rs, 17)), integer(rs, 18)),
                        new NationalIdDetails(rs.getString(19), format(JdbcTimes.timestamp(rs, 20)), integer(rs, 21))))
                .single();
    }

    /** Is there a traveller of the branch with this e-mail and first name (other than {@code id})? */
    public boolean emailExists(PortalSessionUser user, String email, String name, Integer id) {
        if (email == null || name == null) {
            return false;
        }
        Integer count = jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_PAX
                        WHERE LOWER(TRIM(EMAIL)) = ? AND LOWER(TRIM(FIRST_NAME)) = ? AND AGENCY_ID = ? AND BRANCH_ID = ?
                          AND ID <> ?""")
                .params(email.trim().toLowerCase(Locale.ROOT), name.trim().toLowerCase(Locale.ROOT),
                        user.getAgencyCode(), user.getBranchCode(), id == null ? -1 : id)
                .query(Integer.class).single();
        return count != null && count > 0;
    }

    // ---------------------------------------------------------------- write

    @Transactional
    public void create(PortalSessionUser user, TravellerDetails request) {
        Fields fields = fields(request);
        int id = nextPaxId();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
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
                        user.getAgencyCode(), user.getBranchCode(), String.valueOf(user.getUserId()), now, now)
                .update();
        saveDocuments(user, id, request.personalDetails());
    }

    @Transactional
    public void update(PortalSessionUser user, int id, TravellerDetails request) {
        get(user, id); // existence and agency check
        Fields fields = fields(request);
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
                        String.valueOf(user.getUserId()), Timestamp.valueOf(LocalDateTime.now()), id,
                        user.getAgencyCode())
                .update();
        jdbc.sql("DELETE FROM TT_TS_PAX_DOCUMENT WHERE PAX_ID = ?").param(id).update();
        saveDocuments(user, id, request.personalDetails());
    }

    /** Sets (or, without a status, toggles) the traveller's status. */
    @Transactional
    public void changeStatus(PortalSessionUser user, int id, Integer status) {
        Integer current = jdbc.sql("SELECT STATUS FROM TT_TS_PAX WHERE ID = ? AND AGENCY_ID = ?")
                .params(id, user.getAgencyCode())
                .query((rs, i) -> (Integer) rs.getObject(1, Integer.class))
                .optional()
                .orElseThrow(() -> new LegacyErrorModelException(401, AgentRoles.ACCESS_DENIED));
        int newStatus = status != null ? status : (Integer.valueOf(1).equals(current) ? 0 : 1);
        jdbc.sql("""
                        UPDATE TT_TS_PAX SET STATUS = ?, LAST_UPDATION_TIME = ?, UPDATED_BY_AGENT_ID = ?
                        WHERE ID = ? AND AGENCY_ID = ?""")
                .params(newStatus, Timestamp.valueOf(LocalDateTime.now()), String.valueOf(user.getUserId()), id,
                        user.getAgencyCode())
                .update();
    }

    private void saveDocuments(PortalSessionUser user, int paxId, PersonalDetails personal) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int sequence = 1;
        String[][] documents = {{personal.docId(), "0", "DOC"}, {personal.imgId(), "1", "PHOTO"}};
        for (String[] document : documents) {
            if (document[0] == null || document[0].isBlank()) {
                continue;
            }
            String path = attachments.store(document[0], "pax", String.valueOf(paxId));
            jdbc.sql("""
                            INSERT INTO TT_TS_PAX_DOCUMENT
                                (PAX_ID, SEQUENCE, NAME, DOCUMENT_TYPE, DESCRIPTION, PATH, CREATED_BY, CREATION_TIME,
                                 LAST_UPDATED_BY, LAST_MOD_TIME)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(paxId, sequence++, path.substring(path.lastIndexOf('/') + 1), document[1], document[2],
                            path, user.getUserId(), now, user.getUserId(), now)
                    .update();
        }
    }

    /**
     * Next traveller id from {@code TT_SEQUENCES} ({@code PAX_UID}), exactly as legacy Hibernate's table generator:
     * the stored value is used and then incremented. Legacy and this app must take ids from the same counter.
     */
    private int nextPaxId() {
        Integer next = jdbc.sql("SELECT SEQUENCE_NEXT_HI_VALUE FROM TT_SEQUENCES WHERE SEQUENCE_NAME = 'PAX_UID' FOR UPDATE")
                .query(Integer.class).single();
        jdbc.sql("UPDATE TT_SEQUENCES SET SEQUENCE_NEXT_HI_VALUE = ? WHERE SEQUENCE_NAME = 'PAX_UID'")
                .param(next + 1).update();
        return next;
    }

    // ---------------------------------------------------------------- request mapping

    private record Fields(Integer title, String firstName, String lastName, Integer gender, Date dob, String email,
                          String phoneCode, String phone, String nationality, String phoneCode1, String phone1,
                          String address, String passportNumber, Integer passportCountry, Timestamp passportExpiry,
                          String iqamaNumber, Timestamp iqamaExpiry, Integer iqamaCountry, String nationalIdNumber,
                          Timestamp nationalIdExpiry, Integer nationalIdCountry) {
    }

    private static Fields fields(TravellerDetails request) {
        PersonalDetails personal = request == null ? null : request.personalDetails();
        if (personal == null || personal.dateOfBirth() == null) {
            throw new BadRequestException(INVALID_INPUT);
        }
        PassportDetails passport = request.passportDetails();
        IqamaDetails iqama = request.iqamaDetails();
        NationalIdDetails nationalId = request.nationalIdDetails();
        String[] mobile = splitPhone(personal.mobileNumber());
        String[] telephone = splitPhone(personal.telephoneNumber());
        return new Fields(personal.title(), personal.firstName(), personal.lastName(), personal.gender(),
                Date.valueOf(parse(personal.dateOfBirth())), personal.email(), mobile[0], mobile[1],
                personal.countryId() == null ? null : String.valueOf(personal.countryId()), telephone[0], telephone[1],
                personal.address(),
                passport == null ? null : passport.passportNumber(),
                passport == null ? null : passport.issuedCountryId(),
                passport == null ? null : timestamp(passport.expiryDate()),
                iqama == null ? null : iqama.iqamaNumber(),
                iqama == null ? null : timestamp(iqama.expiryDate()),
                iqama == null ? null : iqama.issuedCountryId(),
                nationalId == null ? null : nationalId.nationalIdNumber(),
                nationalId == null ? null : timestamp(nationalId.expiryDate()),
                nationalId == null ? null : nationalId.issuedCountryId());
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(INVALID_INPUT);
        }
    }

    private static Timestamp timestamp(String value) {
        return value == null || value.isBlank() ? null : Timestamp.valueOf(parse(value).atStartOfDay());
    }

    private static String[] splitPhone(String value) {
        if (value == null || value.isBlank()) {
            return new String[]{null, null};
        }
        String[] parts = value.split("-", 2);
        return parts.length == 2 ? parts : new String[]{null, parts[0]};
    }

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
