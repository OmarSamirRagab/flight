package com.odeysys.portal.dashboard.repository;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.portal.dashboard.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** SQL of the agent dashboard: agency logo, wallet, flight report, to-do list and knowledge base. */
@Repository
@RequiredArgsConstructor
public class DashboardRepository {

    private final JdbcClient jdbc;

    public record FinancialRow(double walletAmount, double topupBalance, double topupReverse, double outstanding,
                               int warningPrompt, int creditTerms, LocalDate creditTermsDate, boolean creditAgency,
                               boolean blocked) {
    }

    public record KbRow(int id, String label, String url, String description, LocalDateTime createdAt,
                        LocalDateTime updatedAt, LocalDateTime viewedAt) {
    }

    // ---------------------------------------------------------------- user details

    /** First {@code LOGO} document of type 1 of the agency; null when none. */
    public String findAgencyLogo(Integer groupId) {
        return jdbc.sql("""
                        SELECT doc.PATH FROM TT_ORGANIZATION org
                        JOIN TT_ORG_DOCUMENTS doc ON doc.ORGANIZATION_ID = org.ORGANIZATION_ID
                        WHERE org.GROUP_ID = ? AND doc.DESCRIPTION = 'LOGO' AND doc.DOCUMENT_TYPE = 1
                        ORDER BY doc.SEQUENCE LIMIT 1""")
                .param(groupId)
                .query(String.class)
                .optional().orElse(null);
    }

    // ---------------------------------------------------------------- wallet

    public Optional<FinancialRow> findFinancialRow(String agencyCode) {
        return jdbc.sql("""
                        SELECT WALLET_AMOUNT, TOPUP_BALANCE, TOPUP_REVERSE, ODEYSYS_OS, WARNING_PROMT, CREDIT_TERMS,
                               CREDIT_TERMS_DATE, CREDIT_AGENCY, IS_BLOCKED
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? LIMIT 1""")
                .param(agencyCode)
                .query((rs, i) -> {
                    Date termsDate = rs.getDate(7);
                    return new FinancialRow(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4),
                            rs.getInt(5), rs.getInt(6), termsDate == null ? null : termsDate.toLocalDate(),
                            rs.getInt(8) != 0, rs.getBoolean(9));
                })
                .optional();
    }

    /** {@code TT_TS_AGENT_STAFF.CREDIT_LIMIT} values of the user, as stored (text). */
    public List<String> findAgentCreditLimits(int userId) {
        return jdbc.sql("SELECT CREDIT_LIMIT FROM TT_TS_AGENT_STAFF WHERE USER_ID = ?")
                .param(userId)
                .query(String.class)
                .list();
    }

    // ---------------------------------------------------------------- flight report

    /** Booking status and count of the agency's bookings created in the last {@code days} days (0 = today). */
    public List<long[]> countBookingsByStatus(int days, String agencyCode) {
        return jdbc.sql("""
                        SELECT B.BOOKING_STATUS, COUNT(B.ORDER_ID)
                        FROM TT_TS_FLIGHT_BOOK B
                        INNER JOIN TT_TS_FB_INVOICE_DETAIL A ON A.FB_BOOKING_REF_NO = B.FB_BOOKING_REF_NO
                        INNER JOIN TT_TS_AGENT_ORDER C ON B.ORDER_ID = C.ORDER_ID
                        WHERE B.CREATION_TIME BETWEEN DATE(DATE_ADD(NOW(), INTERVAL ? DAY)) AND NOW()
                          AND C.ORDER_TYPE = 0 AND B.AGENCY_ID = ?
                        GROUP BY B.BOOKING_STATUS""")
                .params(-days, agencyCode)
                .query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)})
                .list();
    }

    // ---------------------------------------------------------------- to-do list

    /** The user's open tasks, earliest due date first. */
    public List<TaskResponse> findOpenTasks(int userId) {
        return jdbc.sql("""
                        SELECT TASK_ID, TASK_DUE_DATE, CREATION_TIME, TASK_MESSAGE FROM TT_TS_AGENT_TODOLIST
                        WHERE CREATED_BY = ? AND TASK_STATUS = 1
                        ORDER BY TASK_DUE_DATE IS NULL, TASK_DUE_DATE ASC""")
                .param(userId)
                .query((rs, i) -> {
                    Timestamp due = JdbcTimes.timestamp(rs, 2);
                    return new TaskResponse(rs.getInt(1), due == null ? null : due.toString(),
                            String.valueOf(JdbcTimes.timestamp(rs, 3)), rs.getString(4));
                })
                .list();
    }

    public void insertTask(String task, Timestamp due, int userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENT_TODOLIST
                            (TASK_MESSAGE, TASK_DUE_DATE, TASK_STATUS, CREATED_BY, CREATION_TIME,
                             LAST_UPDATED_BY, LAST_MOD_TIME)
                        VALUES (?, ?, 1, ?, ?, ?, ?)""")
                .params(task, due, userId, now, userId, now)
                .update();
    }

    /** Updates (and re-opens) a task of the user. */
    public void updateTask(int taskId, String task, Timestamp due, int userId, Timestamp now) {
        jdbc.sql("""
                        UPDATE TT_TS_AGENT_TODOLIST
                        SET TASK_MESSAGE = ?, TASK_DUE_DATE = ?, TASK_STATUS = 1, LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?
                        WHERE TASK_ID = ? AND CREATED_BY = ?""")
                .params(task, due, userId, now, taskId, userId)
                .update();
    }

    /** Soft delete (status 0); returns the number of rows updated. */
    public int softDeleteTask(int taskId) {
        return jdbc.sql("UPDATE TT_TS_AGENT_TODOLIST SET TASK_STATUS = 0 WHERE TASK_ID = ?")
                .param(taskId)
                .update();
    }

    public Integer countTasksOfUser(int taskId, int userId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_TODOLIST WHERE TASK_ID = ? AND CREATED_BY = ?")
                .params(taskId, userId)
                .query(Integer.class)
                .single();
    }

    // ---------------------------------------------------------------- knowledge base

    /** Active knowledge-base items for the country with the user's last view, newest first. */
    public List<KbRow> findKnowledgeBase(int userId, int countryId) {
        return jdbc.sql("""
                        SELECT kb.KB_ID, kb.LABEL, kb.LINK, kb.DESCRIPTION, kb.CREATED_AT, kb.LAST_UPDATED_AT, v.VIEWED_AT
                        FROM TT_KNOWLEDGE_BASE kb
                        LEFT JOIN TT_KNOWLEDGE_BASE_VIEWED_AGENTS v ON v.KB_ID = kb.KB_ID AND v.AGENT_ID = ?
                        WHERE kb.STATUS = 1
                          AND (kb.IS_ALL_COUNTRIES = 1
                               OR EXISTS (SELECT 1 FROM TT_KNOWLEDGE_BASE_COUNTRIES c
                                          WHERE c.KB_ID = kb.KB_ID AND c.COUNTRY_ID = ?))
                        ORDER BY kb.KB_ID DESC""")
                .params(userId, countryId)
                .query((rs, i) -> new KbRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        toLocal(JdbcTimes.timestamp(rs, 5)), toLocal(JdbcTimes.timestamp(rs, 6)), toLocal(JdbcTimes.timestamp(rs, 7))))
                .list();
    }

    /** Active items with this id visible in the country (0 or 1). */
    public Integer countVisibleKnowledgeBase(int id, int countryId) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_KNOWLEDGE_BASE kb
                        WHERE kb.KB_ID = ? AND kb.STATUS = 1
                          AND (kb.IS_ALL_COUNTRIES = 1
                               OR EXISTS (SELECT 1 FROM TT_KNOWLEDGE_BASE_COUNTRIES c
                                          WHERE c.KB_ID = kb.KB_ID AND c.COUNTRY_ID = ?))""")
                .params(id, countryId)
                .query(Integer.class).single();
    }

    public void upsertKnowledgeBaseView(int kbId, int userId, LocalDateTime viewedAt) {
        jdbc.sql("""
                        INSERT INTO TT_KNOWLEDGE_BASE_VIEWED_AGENTS (KB_ID, AGENT_ID, VIEWED_AT) VALUES (?, ?, ?)
                        ON DUPLICATE KEY UPDATE VIEWED_AT = VALUES(VIEWED_AT)""")
                .params(kbId, userId, Timestamp.valueOf(viewedAt))
                .update();
    }

    private static LocalDateTime toLocal(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
