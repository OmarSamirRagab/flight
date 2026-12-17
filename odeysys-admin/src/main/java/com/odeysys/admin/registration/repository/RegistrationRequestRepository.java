package com.odeysys.admin.registration.repository;

import com.odeysys.admin.common.repository.LikePattern;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.registration.dto.RegistrationRow;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** {@code TT_AGENCY_REGISTER}: agencies that registered on the portal. */
@Repository
@RequiredArgsConstructor
public class RegistrationRequestRepository {

    private static final int APPROVED = 2;

    private final JdbcClient jdbc;

    /** Null or blank texts and a null date mean no filter; a negative status any. */
    public record Filter(String agencyName, String contactName, String email, LocalDate date, int status) {
    }

    /** {@code contact*} belong to the person, the other fields to the agency. */
    public record Registration(String agencyName, String contactName, String contactEmail, String contactPhoneCode,
                               String contactPhone, String phoneCode, String phone, Integer countryId, Integer stateId,
                               Integer cityId, String poBox, String fax, String address1, String address2, String url,
                               String remarks, Integer status) {
    }

    /** Last name first, as in legacy. */
    public PaginatedResponse<RegistrationRow> search(Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        String from = " FROM TT_AGENCY_REGISTER" + where(filter, params);
        long total = jdbc.sql("SELECT COUNT(*)" + from).params(params).query(Long.class).single();
        String sql = page.limit("SELECT REGISTRATION_ID, CONTACT_NO, COMPANY_NAME, NAME, CREATION_TIME, EMAIL, REMARKS, STATUS"
                + from + " ORDER BY NAME DESC, REGISTRATION_ID DESC", params);
        return new PaginatedResponse<>(jdbc.sql(sql).params(params)
                .query((rs, i) -> {
                    Timestamp created = rs.getTimestamp(5);
                    return new RegistrationRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            created == null ? null : created.toString(), rs.getString(6), rs.getString(7), rs.getInt(8));
                })
                .list(), total);
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        contains(where, params, "COMPANY_NAME", filter.agencyName());
        contains(where, params, "NAME", filter.contactName());
        contains(where, params, "EMAIL", filter.email());
        if (filter.date() != null) {
            where.append(" AND CREATION_TIME >= ? AND CREATION_TIME < ?");
            params.add(filter.date().atStartOfDay());
            params.add(filter.date().plusDays(1).atStartOfDay());
        }
        if (filter.status() >= 0) {
            where.append(" AND STATUS = ?");
            params.add(filter.status());
        }
        return where.toString();
    }

    private static void contains(StringBuilder where, List<Object> params, String column, String text) {
        if (text != null && !text.isBlank()) {
            where.append(" AND ").append(column).append(" LIKE ?");
            params.add(LikePattern.contains(text));
        }
    }

    public Optional<Registration> find(int id) {
        return jdbc.sql("""
                        SELECT COMPANY_NAME, NAME, EMAIL, PHONE_CODE, CONTACT_NO, PHONE_CODE_ONE, PHONE_NO_ONE, COUNTRY_ID, STATE_ID,
                            CITY_ID, PO_BOX, FAX_NO, ADDRESS_ONE, ADDRESS_TWO, COMPNAY_URL, REMARKS, STATUS
                        FROM TT_AGENCY_REGISTER WHERE REGISTRATION_ID = ?""")
                .param(id)
                .query((rs, i) -> new Registration(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getObject(8, Integer.class),
                        rs.getObject(9, Integer.class), rs.getObject(10, Integer.class), rs.getString(11), rs.getString(12),
                        rs.getString(13), rs.getString(14), rs.getString(15), rs.getString(16), rs.getObject(17, Integer.class)))
                .optional();
    }

    /** Approving keeps the remarks. False when there is no such request or it is already approved. */
    public boolean updateStatus(int id, int status, String remarks, int userId) {
        return jdbc.sql("""
                        UPDATE TT_AGENCY_REGISTER SET STATUS = ?, REMARKS = CASE WHEN ? = 2 THEN REMARKS ELSE ? END,
                            LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?
                        WHERE REGISTRATION_ID = ? AND (STATUS IS NULL OR STATUS <> ?)""")
                .param(status).param(status).param(remarks).param(userId).param(LocalDateTime.now()).param(id).param(APPROVED)
                .update() > 0;
    }
}
