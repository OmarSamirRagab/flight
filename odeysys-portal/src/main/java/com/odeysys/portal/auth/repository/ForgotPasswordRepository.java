package com.odeysys.portal.auth.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** SQL of the forgot / reset password flow ({@code TT_USER}, {@code TT_TS_FORGOT_PASSWORD_LINK}). */
@Repository
@RequiredArgsConstructor
public class ForgotPasswordRepository {

    private final JdbcClient jdbc;

    public record Account(int userId, String userAlias, String firstName, String lastName, int userStatus,
                          int disableSignIn, int userType) {
    }

    public record Link(int id, String token, int attempts, int agentId) {
    }

    public void incrementLinkAttempts(int linkId, int userId) {
        jdbc.sql("""
                        UPDATE TT_TS_FORGOT_PASSWORD_LINK
                        SET LINK_ATTEMPTED_COUNT = LINK_ATTEMPTED_COUNT + 1, LAST_MOD_TIME = ?, LAST_MOD_BY = ?
                        WHERE ID = ?""")
                .params(now(), userId, linkId)
                .update();
    }

    public List<Account> findAccountsByAlias(String alias) {
        return jdbc.sql("""
                        SELECT USER_ID, USER_ALIAS, FIRST_NAME, LAST_NAME, USER_STATUS, DISABLE_SIGNIN, USER_TYPE
                        FROM TT_USER WHERE USER_SCOPE_TYPE <> 1 AND USER_ALIAS = ?""")
                .param(alias)
                .query((rs, i) -> new Account(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5), rs.getInt(6), rs.getInt(7)))
                .list();
    }

    public Optional<Link> latestOpenLink(int userId) {
        return jdbc.sql("""
                        SELECT ID, LINK_TOKEN, LINK_ATTEMPTED_COUNT, AGENT_ID FROM TT_TS_FORGOT_PASSWORD_LINK
                        WHERE AGENT_ID = ? AND LINK_STATUS = 0 AND LINK_EXPIRY_DATE >= ?
                        ORDER BY CREATION_TIME DESC LIMIT 1""")
                .params(userId, now())
                .query((rs, i) -> new Link(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getInt(4)))
                .optional();
    }

    public void insertLink(String upperAgency, int userId, String token, String link) {
        Timestamp now = now();
        jdbc.sql("""
                        INSERT INTO TT_TS_FORGOT_PASSWORD_LINK
                            (AGENCY_ID, AGENT_ID, LINK_URL, LINK_TOKEN, CREATION_TIME, CREATED_BY,
                             LINK_ATTEMPTED_COUNT, LINK_STATUS, LINK_EXPIRY_DATE)
                        VALUES (?, ?, ?, ?, ?, ?, 1, 0, ?)""")
                .params(upperAgency, userId, link, token, now, userId,
                        Timestamp.valueOf(LocalDateTime.now().plusDays(2)))
                .update();
    }

    /** Group name of the agency, {@code null} when there is none. */
    public String findOrganizationName(String upperAgency) {
        return jdbc.sql("""
                        SELECT A.GROUP_NAME FROM TT_USER_GROUP A, TT_ORGANIZATION B
                        WHERE B.ORGANIZATION_ID = ? AND A.GROUP_ID = B.GROUP_ID""")
                .param(upperAgency)
                .query(String.class)
                .list().stream().findFirst().orElse(null);
    }

    public void closeOpenLinks(int userId) {
        jdbc.sql("""
                        UPDATE TT_TS_FORGOT_PASSWORD_LINK SET LINK_STATUS = 1, LAST_MOD_TIME = ?, LAST_MOD_BY = ?
                        WHERE AGENT_ID = ? AND LINK_STATUS = 0""")
                .params(now(), userId, userId)
                .update();
    }

    /** Open, unexpired links of the user at the agency, newest first. */
    public List<Link> findOpenLinks(String agencyCode, String userId) {
        return jdbc.sql("""
                        SELECT ID, LINK_TOKEN, LINK_ATTEMPTED_COUNT, AGENT_ID FROM TT_TS_FORGOT_PASSWORD_LINK
                        WHERE AGENCY_ID = ? AND AGENT_ID = ? AND LINK_STATUS = 0 AND LINK_EXPIRY_DATE >= ?
                        ORDER BY CREATION_TIME DESC""")
                .params(agencyCode, userId, now())
                .query((rs, i) -> new Link(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getInt(4)))
                .list();
    }

    private static Timestamp now() {
        return Timestamp.valueOf(LocalDateTime.now());
    }
}
