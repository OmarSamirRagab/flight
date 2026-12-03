package com.odeysys.portal.setting.agent.repository;

import com.odeysys.portal.setting.agent.dto.AgentRow;
import com.odeysys.portal.setting.agent.dto.CreditLimit;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** SQL of the agency staff management ({@code /v2/setting/travel_agent}). */
@Repository
@RequiredArgsConstructor
public class TravelAgentRepository {

    private final JdbcClient jdbc;

    /** One staff member as stored; {@code position} is the raw {@code TT_TS_AGENT_STAFF.POSITION}. */
    public record Staff(String name, String code, String phone, String code2, String phone2, String email,
                        String email1, LocalDate joined, String position, String address, String creditLimit) {
    }

    /** The FROM / WHERE part of the staff list and its parameters. */
    private record Filter(String from, List<Object> params) {
    }

    private static Filter filter(int groupId, String name, String phone, String email) {
        StringBuilder where = new StringBuilder(" WHERE s.ORGANIZATION_ID = ?");
        List<Object> params = new ArrayList<>();
        params.add(groupId);
        if (name != null && !name.isBlank()) {
            where.append(" AND UPPER(u.FIRST_NAME) LIKE ?");
            params.add("%" + name.toUpperCase(Locale.ROOT) + "%");
        }
        if (email != null && !email.isBlank()) {
            where.append(" AND s.PRIMARY_EMAIL = ?");
            params.add(email);
        }
        if (phone != null && !phone.isBlank()) {
            String[] parts = phone.split("-");
            if (parts.length == 2) {
                where.append(" AND s.PRIMARY_PHONE_CODE = ? AND s.PRIMARY_PHONE = ?");
                params.add(parts[0]);
                params.add(parts[1]);
            } else {
                where.append(" AND s.PRIMARY_PHONE = ?");
                params.add(phone);
            }
        }
        String from = " FROM TT_TS_AGENT_STAFF s JOIN TT_USER u ON u.USER_ID = s.USER_ID" + where;
        return new Filter(from, params);
    }

    public Long countStaff(int groupId, String name, String phone, String email) {
        Filter filter = filter(groupId, name, phone, email);
        return jdbc.sql("SELECT COUNT(s.USER_ID)" + filter.from()).params(filter.params()).query(Long.class).single();
    }

    /** One page of the staff list; all rows when {@code page} or {@code size} is missing or not positive. */
    public List<AgentRow> findStaffPage(int groupId, String name, String phone, String email, Integer page,
                                        Integer size) {
        Filter filter = filter(groupId, name, phone, email);
        String sql = "SELECT s.USER_ID, u.FIRST_NAME, s.PRIMARY_PHONE_CODE, s.PRIMARY_PHONE, s.PRIMARY_EMAIL,"
                + " s.JOINING_DATE, s.POSITION, s.ADDRESS, s.STATUS" + filter.from() + " ORDER BY s.USER_ID DESC";
        List<Object> pageParams = new ArrayList<>(filter.params());
        if (page != null && size != null && page > 0 && size > 0) {
            sql += " LIMIT ?, ?";
            pageParams.add((page - 1) * size);
            pageParams.add(size);
        }
        return jdbc.sql(sql).params(pageParams)
                .query((rs, i) -> {
                    Date joined = rs.getDate(6);
                    return new AgentRow(rs.getInt(1), rs.getString(2), rs.getString(3) + "-" + rs.getString(4),
                            rs.getString(5), joined == null ? null : joined.toLocalDate().toString(),
                            position(rs.getString(7)), rs.getString(8), rs.getInt(9));
                })
                .list();
    }

    public Optional<Staff> findStaff(int id, int groupId) {
        return jdbc.sql("""
                        SELECT u.FIRST_NAME, s.PRIMARY_PHONE_CODE, s.PRIMARY_PHONE, s.SECONDARY_PHONE_CODE, s.SECONDARY_PHONE,
                               s.PRIMARY_EMAIL, s.SECONDARY_EMAIL, s.JOINING_DATE, s.POSITION, s.ADDRESS, s.CREDIT_LIMIT
                        FROM TT_TS_AGENT_STAFF s JOIN TT_USER u ON u.USER_ID = s.USER_ID
                        WHERE s.USER_ID = ? AND s.ORGANIZATION_ID = ?""")
                .params(id, groupId)
                .query((rs, i) -> {
                    Date joined = rs.getDate(8);
                    return new Staff(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getString(7),
                            joined == null ? null : joined.toLocalDate(), rs.getString(9), rs.getString(10),
                            rs.getString(11));
                })
                .optional();
    }

    public List<CreditLimit> findCreditLimits(int agentId) {
        return jdbc.sql("""
                        SELECT AMOUNT, MONTH, YEAR FROM TT_TS_AGENT_CREDIT_LIMIT_SETTINGS
                        WHERE AGENT_ID = ? ORDER BY SEQUENCE""")
                .param(agentId)
                .query((rs, i) -> new CreditLimit(
                        rs.getBigDecimal(1) == null ? null : rs.getBigDecimal(1).toBigInteger(),
                        toInteger(rs.getString(2)), (Integer) rs.getObject(3, Integer.class)))
                .list();
    }

    public List<String> findDocumentPaths(int agentId) {
        return jdbc.sql("SELECT PATH FROM TT_TS_AGENT_DOCUMENT WHERE AGENT_ID = ? ORDER BY SEQUENCE")
                .param(agentId).query(String.class).list();
    }

    /** Inserts the login user; returns the generated USER_ID, null when none came back. */
    public Number insertUser(String alias, String encodedPassword, String mobile, String mobile1, String email,
                             String name, Timestamp now) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_USER (USER_ALIAS, PASSWORD, MOBILE_NUMBER, MOBILE_NUMBER1, EMAIL, FIRST_NAME,
                                             CREATION_TIME, LAST_MOD_TIME, USER_TYPE, USER_STATUS, DISABLE_SIGNIN)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 3, 1, 1)""")
                .params(alias, encodedPassword, mobile, mobile1, email, name, now, now)
                .update(keys, "USER_ID");
        return keys.getKey();
    }

    public void insertGroupMapping(int userId, int groupId) {
        jdbc.sql("INSERT INTO TT_GROUP_USER_MAPPING (USER_ID, GROUP_ID) VALUES (?, ?)")
                .params(userId, groupId).update();
    }

    public void insertStaff(int userId, int groupId, String position, String address, Date joined, String email,
                            String email1, String phone, String phone2, String code, String code2,
                            String creditLimit) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_STAFF
                            (USER_ID, STATUS, APPROVAL_STATUS, ORGANIZATION_ID, POSITION, ADDRESS, JOINING_DATE,
                             PRIMARY_EMAIL, SECONDARY_EMAIL, PRIMARY_PHONE, SECONDARY_PHONE, PRIMARY_PHONE_CODE,
                             SECONDARY_PHONE_CODE, CREDIT_LIMIT)
                        VALUES (?, 1, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(userId, groupId, position, address, joined, email, email1, phone, phone2, code, code2,
                        creditLimit)
                .update();
    }

    public void updateUser(String mobile, String mobile1, String email, String name, Timestamp now, int id) {
        jdbc.sql("""
                        UPDATE TT_USER SET MOBILE_NUMBER = ?, MOBILE_NUMBER1 = ?, EMAIL = ?, FIRST_NAME = ?, LAST_MOD_TIME = ?
                        WHERE USER_ID = ?""")
                .params(mobile, mobile1, email, name, now, id)
                .update();
    }

    public void updateStaff(String position, String address, Date joined, String email, String email1, String phone,
                            String phone2, String code, String code2, String creditLimit, int id, int groupId) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_STAFF
                        SET POSITION = ?, ADDRESS = ?, JOINING_DATE = ?, PRIMARY_EMAIL = ?, SECONDARY_EMAIL = ?,
                            PRIMARY_PHONE = ?, SECONDARY_PHONE = ?, PRIMARY_PHONE_CODE = ?, SECONDARY_PHONE_CODE = ?,
                            CREDIT_LIMIT = ?, APPROVAL_STATUS = 0
                        WHERE USER_ID = ? AND ORGANIZATION_ID = ?""")
                .params(position, address, joined, email, email1, phone, phone2, code, code2, creditLimit, id,
                        groupId)
                .update();
    }

    public void deleteCreditLimits(int agentId) {
        jdbc.sql("DELETE FROM TT_TS_AGENT_CREDIT_LIMIT_SETTINGS WHERE AGENT_ID = ?").param(agentId).update();
    }

    public void deleteDocuments(int agentId) {
        jdbc.sql("DELETE FROM TT_TS_AGENT_DOCUMENT WHERE AGENT_ID = ?").param(agentId).update();
    }

    public void updateStaffStatus(int status, int id, int groupId) {
        jdbc.sql("UPDATE TT_TS_AGENT_STAFF SET STATUS = ? WHERE USER_ID = ? AND ORGANIZATION_ID = ?")
                .params(status, id, groupId).update();
    }

    public void updateUserStatus(int status, Timestamp now, int id) {
        jdbc.sql("UPDATE TT_USER SET USER_STATUS = ?, LAST_MOD_TIME = ? WHERE USER_ID = ?")
                .params(status, now, id).update();
    }

    /** The staff member's status; empty when the id is not staff of the agency. */
    public Optional<Integer> findStaffStatus(int id, int groupId) {
        return jdbc.sql("SELECT STATUS FROM TT_TS_AGENT_STAFF WHERE USER_ID = ? AND ORGANIZATION_ID = ?")
                .params(id, groupId)
                .query((rs, i) -> rs.getInt(1))
                .optional();
    }

    public void insertCreditLimit(int agentId, int sequence, String month, Integer year, BigDecimal amount) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_CREDIT_LIMIT_SETTINGS (AGENT_ID, SEQUENCE, MONTH, YEAR, AMOUNT)
                        VALUES (?, ?, ?, ?, ?)""")
                .params(agentId, sequence, month, year, amount)
                .update();
    }

    public void insertDocument(int agentId, int sequence, String name, String path, Integer userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_DOCUMENT
                            (AGENT_ID, SEQUENCE, NAME, DOCUMENT_TYPE, DESCRIPTION, PATH, CREATED_BY, CREATION_TIME,
                             LAST_UPDATED_BY, LAST_MOD_TIME)
                        VALUES (?, ?, ?, 0, 'DOC', ?, ?, ?, ?, ?)""")
                .params(agentId, sequence, name, path, userId, now, userId, now)
                .update();
    }

    /** Users whose login name is one of the two aliases, other than {@code exceptUserId}. */
    public Integer countAliases(String email, String alias, int exceptUserId) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_USER WHERE USER_ALIAS IN (?, ?) AND USER_ID <> ?""")
                .params(email, alias, exceptUserId)
                .query(Integer.class).single();
    }

    /** First contact e-mail of the agency. */
    public Optional<String> findAgencyContactEmail(String agencyCode) {
        return jdbc.sql(
                        "SELECT EMAIL FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = ? AND EMAIL IS NOT NULL LIMIT 1")
                .param(agencyCode).query(String.class).optional();
    }

    /** Legacy position mapping: "0" → 0, "1" → 1, anything else → 2. */
    public static int position(String value) {
        if ("0".equals(value)) {
            return 0;
        }
        return "1".equals(value) ? 1 : 2;
    }

    private static Integer toInteger(String value) {
        try {
            return value == null ? null : Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
