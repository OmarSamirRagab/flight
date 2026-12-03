package com.odeysys.portal.dashboard.service;

import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.dashboard.dto.FlightReportResponse;
import com.odeysys.portal.dashboard.dto.KnowledgeBaseItem;
import com.odeysys.portal.dashboard.dto.MessageResponse;
import com.odeysys.portal.dashboard.dto.TaskRequest;
import com.odeysys.portal.dashboard.dto.TaskResponse;
import com.odeysys.portal.dashboard.dto.WalletResponse;
import com.odeysys.portal.dashboard.dto.LoggedUserResponse;
import com.odeysys.portal.dashboard.repository.DashboardRepository;
import com.odeysys.portal.dashboard.repository.DashboardRepository.FinancialRow;
import com.odeysys.portal.dashboard.repository.DashboardRepository.KbRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private final DashboardRepository repository;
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
            return repository.findAgencyLogo(Integer.valueOf(groupId));
        } catch (RuntimeException e) {
            log.error("[DashboardService][agencyLogo] group {}", groupId, e);
            return null;
        }
    }

    // ---------------------------------------------------------------- wallet

    /**
     * Header wallet (legacy {@code DashBoardInterceptor} + {@code getOdeysysCreditWallet}). Read-only: legacy also
     * netted outstanding against the top-up balance with an UPDATE on every dashboard request; that write is not
     * repeated here (the legacy portal keeps doing it while both run).
     */
    public WalletResponse wallet(PortalSessionUser agent) {
        Optional<FinancialRow> found = repository.findFinancialRow(agent.getAgencyCode());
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
        return repository.findAgentCreditLimits(userId).stream().findFirst()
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
            List<long[]> rows = repository.countBookingsByStatus(days, agent.getAgencyCode());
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
        return repository.findOpenTasks(agent.getUserId());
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
                repository.insertTask(request.task(), due, agent.getUserId(), now);
                return new MessageResponse(TASK_ADDED);
            }
            repository.updateTask(request.id(), request.task(), due, agent.getUserId(), now);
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
            int updated = repository.softDeleteTask(taskId);
            return new MessageResponse(updated > 0 ? TASK_DELETED : TASK_NOT_FOUND);
        } catch (RuntimeException e) {
            log.error("[DashboardService][deleteTask] task {}", taskId, e);
            throw LegacyApiException.badRequest(SOMETHING_WENT_WRONG);
        }
    }

    private void requireOwnTask(int taskId, int userId) {
        Integer count = repository.countTasksOfUser(taskId, userId);
        if (count == null || count == 0) {
            throw LegacyErrorModelException.unauthorized();
        }
    }

    // ---------------------------------------------------------------- knowledge base

    /**
     * Active knowledge-base items for the agent's country, newest first. Items older than
     * {@code KNOWLEDGE_BASE_NEW_TAG_DAYS} that the agent never opened are marked viewed, as legacy did.
     */
    @Transactional
    public List<KnowledgeBaseItem> knowledgeBase(PortalSessionUser agent) {
        int countryId = agent.getCountryId() == null ? 0 : Integer.parseInt(agent.getCountryId());
        List<KbRow> rows = repository.findKnowledgeBase(agent.getUserId(), countryId);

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
        Integer visible = repository.countVisibleKnowledgeBase(id, countryId);
        if (visible == null || visible == 0) {
            throw new NotFoundException("Knowledge base item " + id + " not found");
        }
        markViewed(id, agent.getUserId());
    }

    private LocalDateTime markViewed(int kbId, int userId) {
        LocalDateTime now = LocalDateTime.now();
        repository.upsertKnowledgeBaseView(kbId, userId, now);
        return now;
    }
}
