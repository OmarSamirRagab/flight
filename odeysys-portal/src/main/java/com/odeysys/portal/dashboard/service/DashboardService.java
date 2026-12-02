package com.odeysys.portal.dashboard.service;

import com.odeysys.common.jdbc.JdbcTimes;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.SystemSettingService;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.dashboard.dto.DashboardDtos.FlightReportResponse;
import com.odeysys.portal.dashboard.dto.DashboardDtos.KnowledgeBaseItem;
import com.odeysys.portal.dashboard.dto.DashboardDtos.MessageResponse;
import com.odeysys.portal.dashboard.dto.DashboardDtos.TaskRequest;
import com.odeysys.portal.dashboard.dto.DashboardDtos.TaskResponse;
import com.odeysys.portal.dashboard.dto.DashboardDtos.WalletResponse;
import com.odeysys.portal.dashboard.dto.LoggedUserResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Agent dashboard. Port of legacy {@code DashboardAppServiceImpl} and the {@code DashBoardInterceptor} wallet. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardService {

    static final String TASK_ADDED = "Task Added successfully.";
    static final String TASK_UPDATED = "Task Updated successfully.";
    static final String TASK_DELETED = "Task deleted successfully.";
    static final String TASK_NOT_FOUND = "Task not found.";
    static final String SOMETHING_WENT_WRONG = "Something went wrong.";
    static final String KB_NEW_TAG_DAYS = "KNOWLEDGE_BASE_NEW_TAG_DAYS";

    /** Booking statuses counted as ticketed: BOOKED (2) and REISSUED (7). */
    private static final Set<Integer> TICKETED_STATUSES = Set.of(2, 7);
    /** Legacy {@code periodTime}: 1 = last 7 days, 2 = last 30, 3 = last 365, anything else = today. */
    private static final Map<String, Integer> PERIOD_DAYS = Map.of("1", 7, "2", 30, "3", 365);

    private final JdbcClient jdbc;
    private final SystemSettingService settings;

    // ---------------------------------------------------------------- user details

    public LoggedUserResponse userDetails(PortalSessionUser agent) {
        return new LoggedUserResponse(
                agent.getUserId(),
                agent.getUserAlias(),
                agent.getAgentName() == null ? null : agent.getAgentName().trim(),
                agent.getEmail(),
                agent.getUserType(),
                agent.getAgentType(),
                agent.getAgentId() == null ? null : Integer.valueOf(agent.getAgentId()),
                agent.getAgencyName(),
                agent.getAgencyCode(),
                agent.getPhoneNumber(),
                agencyLogo(agent.getAgentId()),
                agent.isTransferPnr(),
                agent.isImportPnr(),
                agent.isNativeCommand());
    }

    /** First {@code LOGO} document of type 1 of the agency (legacy {@code fetchPic}); null when none or on error. */
    private String agencyLogo(String groupId) {
        if (groupId == null) {
            return null;
        }
        try {
            return jdbc.sql("""
                            SELECT doc.PATH FROM TT_ORGANIZATION org
                            JOIN TT_ORG_DOCUMENTS doc ON doc.ORGANIZATION_ID = org.ORGANIZATION_ID
                            WHERE org.GROUP_ID = ? AND doc.DESCRIPTION = 'LOGO' AND doc.DOCUMENT_TYPE = 1
                            ORDER BY doc.SEQUENCE LIMIT 1""")
                    .param(Integer.valueOf(groupId))
                    .query(String.class)
                    .optional().orElse(null);
        } catch (RuntimeException e) {
            log.error("[DashboardService][agencyLogo] group {}", groupId, e);
            return null;
        }
    }

    // ---------------------------------------------------------------- wallet

    private record FinancialRow(double walletAmount, double topupBalance, double topupReverse, double outstanding,
                                int warningPrompt, int creditTerms, LocalDate creditTermsDate, boolean creditAgency,
                                boolean blocked) {
    }

    /**
     * Header wallet (legacy {@code DashBoardInterceptor} + {@code getOdeysysCreditWallet}). Read-only: legacy also
     * netted outstanding against the top-up balance with an UPDATE on every dashboard request; that write is not
     * repeated here (the legacy portal keeps doing it while both run).
     */
    public WalletResponse wallet(PortalSessionUser agent) {
        Optional<FinancialRow> found = jdbc.sql("""
                        SELECT WALLET_AMOUNT, TOPUP_BALANCE, TOPUP_REVERSE, ODEYSYS_OS, WARNING_PROMT, CREDIT_TERMS,
                               CREDIT_TERMS_DATE, CREDIT_AGENCY, IS_BLOCKED
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? LIMIT 1""")
                .param(agent.getAgencyCode())
                .query((rs, i) -> {
                    Date termsDate = rs.getDate(7);
                    return new FinancialRow(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4),
                            rs.getInt(5), rs.getInt(6), termsDate == null ? null : termsDate.toLocalDate(),
                            rs.getInt(8) != 0, rs.getBoolean(9));
                })
                .optional();
        if (found.isEmpty()) {
            return new WalletResponse(0, agent.getAgencyCurrency(), false, 0, false);
        }
        FinancialRow row = found.get();

        double balance;
        double agentPercent = agentCreditPercent(agent.getUserId());
        if (agentPercent > 0) {
            // The agent may use only a share of the agency's balance (legacy getCreditWallet).
            balance = (row.creditAgency() ? row.walletAmount() : row.topupBalance()) * agentPercent / 100;
        } else {
            balance = row.creditAgency() ? row.walletAmount() - row.topupReverse() : row.topupBalance();
        }
        // Warn once the credit terms plus the warning window have passed while something is still outstanding.
        boolean reachable = row.warningPrompt() > 0 && row.outstanding() != 0 && row.creditTermsDate() != null
                && LocalDate.now().isAfter(row.creditTermsDate().plusDays(row.warningPrompt() - row.creditTerms()));
        return new WalletResponse(balance, agent.getAgencyCurrency(), row.blocked(), row.outstanding(), reachable);
    }

    /** {@code TT_TS_AGENT_STAFF.CREDIT_LIMIT}: percentage of the agency balance the agent may use (0 = all). */
    private double agentCreditPercent(int userId) {
        return jdbc.sql("SELECT CREDIT_LIMIT FROM TT_TS_AGENT_STAFF WHERE USER_ID = ?")
                .param(userId)
                .query(String.class)
                .list().stream().findFirst()
                .filter(value -> value != null && !value.isBlank())
                .map(value -> {
                    try {
                        return Double.parseDouble(value.trim());
                    } catch (NumberFormatException e) {
                        return 0d;
                    }
                })
                .orElse(0d);
    }

    // ---------------------------------------------------------------- flight report

    /** Bookings of the agency in the period, split into ticketed and pending (legacy {@code dashboardReportGetRest}). */
    public FlightReportResponse flightReport(PortalSessionUser agent, String periodTime) {
        int days = PERIOD_DAYS.getOrDefault(periodTime, 0);
        try {
            List<long[]> rows = jdbc.sql("""
                            SELECT B.BOOKING_STATUS, COUNT(B.ORDER_ID)
                            FROM TT_TS_FLIGHT_BOOK B
                            INNER JOIN TT_TS_FB_INVOICE_DETAIL A ON A.FB_BOOKING_REF_NO = B.FB_BOOKING_REF_NO
                            INNER JOIN TT_TS_AGENT_ORDER C ON B.ORDER_ID = C.ORDER_ID
                            WHERE B.CREATION_TIME BETWEEN DATE(DATE_ADD(NOW(), INTERVAL ? DAY)) AND NOW()
                              AND C.ORDER_TYPE = 0 AND B.AGENCY_ID = ?
                            GROUP BY B.BOOKING_STATUS""")
                    .params(-days, agent.getAgencyCode())
                    .query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)})
                    .list();
            long ticketed = rows.stream().filter(r -> TICKETED_STATUSES.contains((int) r[0])).mapToLong(r -> r[1]).sum();
            long pending = rows.stream().filter(r -> !TICKETED_STATUSES.contains((int) r[0])).mapToLong(r -> r[1]).sum();
            return new FlightReportResponse(ticketed, pending, ticketed + pending);
        } catch (RuntimeException e) {
            log.error("[DashboardService][flightReport] agency {}", agent.getAgencyCode(), e);
            return new FlightReportResponse(0, 0, 0);
        }
    }

    // ---------------------------------------------------------------- to-do list

    /** The agent's open tasks, earliest due date first. */
    public List<TaskResponse> tasks(PortalSessionUser agent) {
        return jdbc.sql("""
                        SELECT TASK_ID, TASK_DUE_DATE, CREATION_TIME, TASK_MESSAGE FROM TT_TS_AGENT_TODOLIST
                        WHERE CREATED_BY = ? AND TASK_STATUS = 1
                        ORDER BY TASK_DUE_DATE IS NULL, TASK_DUE_DATE ASC""")
                .param(agent.getUserId())
                .query((rs, i) -> {
                    Timestamp due = JdbcTimes.timestamp(rs, 2);
                    return new TaskResponse(rs.getInt(1), due == null ? null : due.toString(),
                            String.valueOf(JdbcTimes.timestamp(rs, 3)), rs.getString(4));
                })
                .list();
    }

    /** Adds a task, or updates one the agent owns (an update also re-opens a deleted task, as legacy). */
    @Transactional
    public MessageResponse saveTask(PortalSessionUser agent, TaskRequest request) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        Timestamp due = request.date() == null ? null : Timestamp.valueOf(request.date().atStartOfDay());
        if (request.id() != null) {
            requireOwnTask(request.id(), agent.getUserId());
        }
        try {
            if (request.id() == null) {
                jdbc.sql("""
                                INSERT INTO TT_TS_AGENT_TODOLIST
                                    (TASK_MESSAGE, TASK_DUE_DATE, TASK_STATUS, CREATED_BY, CREATION_TIME,
                                     LAST_UPDATED_BY, LAST_MOD_TIME)
                                VALUES (?, ?, 1, ?, ?, ?, ?)""")
                        .params(request.task(), due, agent.getUserId(), now, agent.getUserId(), now)
                        .update();
                return new MessageResponse(TASK_ADDED);
            }
            jdbc.sql("""
                            UPDATE TT_TS_AGENT_TODOLIST
                            SET TASK_MESSAGE = ?, TASK_DUE_DATE = ?, TASK_STATUS = 1, LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?
                            WHERE TASK_ID = ? AND CREATED_BY = ?""")
                    .params(request.task(), due, agent.getUserId(), now, request.id(), agent.getUserId())
                    .update();
            return new MessageResponse(TASK_UPDATED);
        } catch (RuntimeException e) {
            log.error("[DashboardService][saveTask] agent {}", agent.getUserId(), e);
            throw LegacyApiException.badRequest(SOMETHING_WENT_WRONG);
        }
    }

    /** Soft delete (status 0) of a task the agent owns. */
    @Transactional
    public MessageResponse deleteTask(PortalSessionUser agent, int taskId) {
        requireOwnTask(taskId, agent.getUserId());
        try {
            int updated = jdbc.sql("UPDATE TT_TS_AGENT_TODOLIST SET TASK_STATUS = 0 WHERE TASK_ID = ?")
                    .param(taskId)
                    .update();
            return new MessageResponse(updated > 0 ? TASK_DELETED : TASK_NOT_FOUND);
        } catch (RuntimeException e) {
            log.error("[DashboardService][deleteTask] task {}", taskId, e);
            throw LegacyApiException.badRequest(SOMETHING_WENT_WRONG);
        }
    }

    private void requireOwnTask(int taskId, int userId) {
        Integer count = jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_TODOLIST WHERE TASK_ID = ? AND CREATED_BY = ?")
                .params(taskId, userId)
                .query(Integer.class)
                .single();
        if (count == null || count == 0) {
            throw LegacyErrorModelException.unauthorized();
        }
    }

    // ---------------------------------------------------------------- knowledge base

    private record KbRow(int id, String label, String url, String description, LocalDateTime createdAt,
                         LocalDateTime updatedAt, LocalDateTime viewedAt) {
    }

    /**
     * Active knowledge-base items for the agent's country, newest first. Items older than
     * {@code KNOWLEDGE_BASE_NEW_TAG_DAYS} that the agent never opened are marked viewed, as legacy did.
     */
    @Transactional
    public List<KnowledgeBaseItem> knowledgeBase(PortalSessionUser agent) {
        int countryId = agent.getCountryId() == null ? 0 : Integer.parseInt(agent.getCountryId());
        List<KbRow> rows = jdbc.sql("""
                        SELECT kb.KB_ID, kb.LABEL, kb.LINK, kb.DESCRIPTION, kb.CREATED_AT, kb.LAST_UPDATED_AT, v.VIEWED_AT
                        FROM TT_KNOWLEDGE_BASE kb
                        LEFT JOIN TT_KNOWLEDGE_BASE_VIEWED_AGENTS v ON v.KB_ID = kb.KB_ID AND v.AGENT_ID = ?
                        WHERE kb.STATUS = 1
                          AND (kb.IS_ALL_COUNTRIES = 1
                               OR EXISTS (SELECT 1 FROM TT_KNOWLEDGE_BASE_COUNTRIES c
                                          WHERE c.KB_ID = kb.KB_ID AND c.COUNTRY_ID = ?))
                        ORDER BY kb.KB_ID DESC""")
                .params(agent.getUserId(), countryId)
                .query((rs, i) -> new KbRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        toLocal(JdbcTimes.timestamp(rs, 5)), toLocal(JdbcTimes.timestamp(rs, 6)), toLocal(JdbcTimes.timestamp(rs, 7))))
                .list();

        int newTagDays = settings.getValue(KB_NEW_TAG_DAYS).map(String::trim).map(Integer::parseInt).orElse(0);
        LocalDateTime newSince = LocalDateTime.now().minusDays(newTagDays);
        return rows.stream().map(row -> {
            LocalDateTime viewedAt = row.viewedAt();
            if (viewedAt == null && row.createdAt() != null && row.createdAt().isBefore(newSince)) {
                viewedAt = markViewed(row.id(), agent.getUserId());
            }
            int status = viewedAt == null ? 0
                    : (row.updatedAt() != null && row.updatedAt().isAfter(viewedAt) ? 1 : 2);
            return new KnowledgeBaseItem(row.id(), row.label(), row.url(), row.description(), status);
        }).toList();
    }

    /** {@code PATCH /knowledge-base/{id}/viewed}: only for an item the agent can see. */
    @Transactional
    public void markKnowledgeBaseViewed(PortalSessionUser agent, int id) {
        int countryId = agent.getCountryId() == null ? 0 : Integer.parseInt(agent.getCountryId());
        Integer visible = jdbc.sql("""
                        SELECT COUNT(*) FROM TT_KNOWLEDGE_BASE kb
                        WHERE kb.KB_ID = ? AND kb.STATUS = 1
                          AND (kb.IS_ALL_COUNTRIES = 1
                               OR EXISTS (SELECT 1 FROM TT_KNOWLEDGE_BASE_COUNTRIES c
                                          WHERE c.KB_ID = kb.KB_ID AND c.COUNTRY_ID = ?))""")
                .params(id, countryId)
                .query(Integer.class).single();
        if (visible == null || visible == 0) {
            throw new NotFoundException("Knowledge base item " + id + " not found");
        }
        markViewed(id, agent.getUserId());
    }

    private LocalDateTime markViewed(int kbId, int userId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        INSERT INTO TT_KNOWLEDGE_BASE_VIEWED_AGENTS (KB_ID, AGENT_ID, VIEWED_AT) VALUES (?, ?, ?)
                        ON DUPLICATE KEY UPDATE VIEWED_AT = VALUES(VIEWED_AT)""")
                .params(kbId, userId, Timestamp.valueOf(now))
                .update();
        return now;
    }

    private static LocalDateTime toLocal(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
