package com.odeysys.admin.auth.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Reads and writes of the admin forgot-password flow: {@code TT_USER} lookup and {@code TT_TS_FORGOT_PASSWORD_LINK},
 * same tables and filters as legacy ({@code UserUtil.preparedQueryByUserNameType},
 * {@code FORGOT_PASSWORD_LINK_DETAILS_ADMIN}, {@code LastUnUsedResetLink}, ...). Parameters are bound (legacy
 * concatenated the user name into HQL).
 */
@Repository
@RequiredArgsConstructor
public class AdminPasswordRepository {

    private final JdbcClient jdbc;

    public record Account(int userId, String userAlias, String firstName, String lastName, String email,
                          int userStatus, int userType) {
    }

    /** Legacy {@code FROM User U WHERE U.userAlias = ? and U.userType != 3}, first row (no ORDER BY, as legacy). */
    public Optional<Account> findAccount(String userName) {
        return jdbc.sql("""
                        SELECT USER_ID, USER_ALIAS, FIRST_NAME, LAST_NAME, EMAIL, USER_STATUS, USER_TYPE
                        FROM TT_USER WHERE USER_ALIAS = ? AND USER_TYPE <> 3
                        LIMIT 1""")
                .param(userName)
                .query((rs, i) -> new Account(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getInt(6), rs.getInt(7)))
                .optional();
    }

    /** Legacy {@code getUserMappingAuthorized(userId, "")}: the organization of the user's groups, if any. */
    public Optional<String> findOrganizationId(int userId) {
        return jdbc.sql("""
                        SELECT om.ORGANIZATION_ID FROM TT_ORGANIZATION om
                        WHERE om.GROUP_ID IN (SELECT gu.GROUP_ID FROM TT_GROUP_USER_MAPPING gu WHERE gu.USER_ID = ?)
                        LIMIT 1""")
                .param(userId)
                .query(String.class)
                .optional();
    }

    /** Legacy {@code ORG_NAME_FROM_ORG_ID}: group name of the organization, {@code null} when there is none. */
    public String findOrganizationName(String organizationId) {
        if (organizationId == null) {
            return null;
        }
        return jdbc.sql("""
                        SELECT A.GROUP_NAME FROM TT_USER_GROUP A, TT_ORGANIZATION B
                        WHERE B.ORGANIZATION_ID = ? AND A.GROUP_ID = B.GROUP_ID""")
                .param(organizationId)
                .query(String.class)
                .list().stream().findFirst().orElse(null);
    }

    public record Link(int id, String token, int attempts, int userId) {
    }

    /** Legacy {@code LastUnUsedResetLink}: newest open, unexpired link of the user. */
    public Optional<Link> latestOpenLink(int userId) {
        return jdbc.sql("""
                        SELECT ID, LINK_TOKEN, LINK_ATTEMPTED_COUNT, AGENT_ID FROM TT_TS_FORGOT_PASSWORD_LINK
                        WHERE AGENT_ID = ? AND LINK_STATUS = 0 AND LINK_EXPIRY_DATE >= ?
                        ORDER BY CREATION_TIME DESC LIMIT 1""")
                .params(userId, now())
                .query((rs, i) -> new Link(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getInt(4)))
                .optional();
    }

    /** Legacy {@code FORGOT_PASSWORD_LINK_DETAILS_ADMIN}: an open, unexpired link of the user with this token. */
    public Optional<Link> findOpenLink(int userId, String token) {
        return jdbc.sql("""
                        SELECT ID, LINK_TOKEN, LINK_ATTEMPTED_COUNT, AGENT_ID FROM TT_TS_FORGOT_PASSWORD_LINK
                        WHERE AGENT_ID = ? AND LINK_STATUS = 0 AND LINK_EXPIRY_DATE >= ? AND LINK_TOKEN = ?
                        ORDER BY CREATION_TIME DESC LIMIT 1""")
                .params(userId, now(), token)
                .query((rs, i) -> new Link(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getInt(4)))
                .optional();
    }

    /** Legacy {@code createUserForgotPasswordLink}: valid 2 days, one attempt so far. */
    public void insertLink(String organizationId, int userId, String token, String link) {
        Timestamp now = now();
        jdbc.sql("""
                        INSERT INTO TT_TS_FORGOT_PASSWORD_LINK
                            (AGENCY_ID, AGENT_ID, LINK_URL, LINK_TOKEN, CREATION_TIME, CREATED_BY,
                             LINK_ATTEMPTED_COUNT, LINK_STATUS, LINK_EXPIRY_DATE)
                        VALUES (?, ?, ?, ?, ?, ?, 1, 0, ?)""")
                .params(organizationId, userId, link, token, now, userId,
                        Timestamp.valueOf(LocalDateTime.now().plusDays(2)))
                .update();
    }

    /** Legacy {@code updateUserForgotPasswordLink}: the same link was mailed again. */
    public void incrementLinkAttempts(int linkId, int userId) {
        jdbc.sql("""
                        UPDATE TT_TS_FORGOT_PASSWORD_LINK
                        SET LINK_ATTEMPTED_COUNT = LINK_ATTEMPTED_COUNT + 1, LAST_MOD_TIME = ?, LAST_MOD_BY = ?
                        WHERE ID = ?""")
                .params(now(), userId, linkId)
                .update();
    }

    /** Closes every open link of the user (legacy closed only the one used). */
    public void closeOpenLinks(int userId) {
        jdbc.sql("""
                        UPDATE TT_TS_FORGOT_PASSWORD_LINK SET LINK_STATUS = 1, LAST_MOD_TIME = ?, LAST_MOD_BY = ?
                        WHERE AGENT_ID = ? AND LINK_STATUS = 0""")
                .params(now(), userId, userId)
                .update();
    }

    private static Timestamp now() {
        return Timestamp.valueOf(LocalDateTime.now());
    }
}
