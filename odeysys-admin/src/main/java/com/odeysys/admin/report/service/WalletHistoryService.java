package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.WalletHistoryRow;
import com.odeysys.admin.report.repository.WalletHistoryRepository;
import com.odeysys.admin.report.repository.WalletHistoryRepository.Organization;
import com.odeysys.admin.report.repository.WalletHistoryRepository.Result;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * The wallet history of one branch or agency (legacy {@code ReportsApplicationServiceImpl.getWalletHistoryReport},
 * {@code WalletHistoryResult} and {@code WalletHistoryExcelBuilder}), scoped like the other reports.
 */
@Service
@RequiredArgsConstructor
public class WalletHistoryService {

    static final List<String> HEADERS = List.of("ID", "Creation Time", "Agency ID", "Order ID", "Transaction ID", "Type",
            "Credit Amount", "Debit Amount", "Currency");

    private final WalletHistoryRepository repository;
    private final ReportScopeService scopes;

    /**
     * A page (from 1; one below is the first) when both a page and a size are given, else every line; an empty page is
     * legacy's {@code {"payload":null,"total":0}}.
     */
    public PaginatedResponse<WalletHistoryRow> search(AdminSessionUser user, int groupId, String fromDate, String toDate,
                                                      Integer page, Integer size) {
        Integer limit = null;
        Integer offset = null;
        if (page != null && size != null) {
            limit = Math.max(size, 0);
            offset = (Math.max(page, 1) - 1) * limit;
        }
        Result result = run(user, groupId, fromDate, toDate, limit, offset);
        if (result.rows().isEmpty()) {
            return new PaginatedResponse<>(null, 0);
        }
        return new PaginatedResponse<>(result.rows(), result.total());
    }

    /** Every line in legacy's "Wallet History" sheet. */
    public LegacyXls excel(AdminSessionUser user, int groupId, String fromDate, String toDate) {
        LegacyXls xls = new LegacyXls("Wallet History", 10).titleAt(1, "Wallet History" + LocalDate.now(), 11, 2)
                .greenHeader(HEADERS);
        for (WalletHistoryRow row : run(user, groupId, fromDate, toDate, null, null).rows()) {
            xls.row(Arrays.asList(row.id(), row.creationTime() == null ? "" : new Date(row.creationTime()).toString(),
                    text(row.organizationId()), text(row.orderId()), text(row.transactionId()), text(row.type()),
                    row.creditAmount(), row.debitAmount(), text(row.currency())));
        }
        return xls;
    }

    private Result run(AdminSessionUser user, int groupId, String fromDate, String toDate, Integer limit,
                       Integer offset) {
        LocalDate from = day(fromDate);
        LocalDate to = day(toDate);
        Optional<Organization> organization = repository.findOrganization(groupId);
        if (organization.isPresent() && organization.get().type() == 3 && organization.get().parentGroup() != null) {
            scopes.resolve(user, List.of(organization.get().parentGroup()), List.of(groupId));
        } else {
            scopes.resolve(user, List.of(groupId), List.of());
        }
        return repository.run(organization.map(Organization::code).orElse(null), from.atStartOfDay(),
                to.atStartOfDay(), limit, offset);
    }

    private static LocalDate day(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            // legacy hid the error behind an empty page
            throw new BadRequestException("Invalid date format. Expected yyyy-MM-dd");
        }
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
