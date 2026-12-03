package com.odeysys.portal.quote.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quote.dto.QuoteSearch;
import com.odeysys.portal.quote.dto.RejectRequest;
import com.odeysys.portal.quote.repository.QuoteRepository;
import com.odeysys.portal.report.excel.LegacyXls;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;

/**
 * Saved quotes: the spreadsheet download and rejecting a quote. Filters are bound parameters and both are limited
 * to the caller's agency (legacy let anyone reject any quote).
 */
@Service
@RequiredArgsConstructor
public class QuoteService {

    static final List<String> REJECT_REMARKS = List.of("", "Changes & new quote issued", "Cost", "No response",
            "Options not suitable", "Trip cancelled", "Other");
    private static final DateTimeFormatter REQUEST_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final QuoteRepository repository;

    /** {@code POST /v2/booking/downloadMyQuotes}: the quote report, ready to be written to the response. */
    public LegacyXls download(PortalSessionUser user, QuoteSearch search) {
        LocalDate from = null;
        LocalDate to = null;
        if (notBlank(search.fromDate()) && notBlank(search.toDate())) {
            from = parse(search.fromDate());
            to = parse(search.toDate());
        }
        Integer createdBy = AgentRoles.isPlainAgent(user) ? user.getUserId() : null;

        LegacyXls xls = new LegacyXls("Quote Report", 18).title(" Quote Report ", 11, 3)
                .header(List.of("Sn No.", "Quote No.", "Client/ Passenger Name", "Email Id", "Product Type",
                        "Date Created", "Agent Name", "Status", "Travel Date"));
        int[] n = {1};
        repository.forEachQuote(user.getAgentId(), search, from, to, createdBy, row -> {
            xls.row(Arrays.asList(n[0]++, row.quotationId(), row.clientName(), row.clientEmail(), "Flight",
                    isoDay(row.creationTime()), row.agencyName(), statusName(row.status()), isoDay(row.travelDate())));
        });
        return xls;
    }

    /** {@code PATCH /v2/booking/rejectMyQuotesStatus/{quotesNo}}: false when the quote is not the agency's. */
    public boolean reject(PortalSessionUser user, String quotesNo, RejectRequest request) {
        if (request.remarks() < 0 || request.remarks() >= REJECT_REMARKS.size()) {
            throw new BadRequestException("Invalid remarks");
        }
        int updated = repository.updateStatus(request.status(), REJECT_REMARKS.get(request.remarks()),
                Timestamp.valueOf(LocalDateTime.now()), quotesNo, user.getAgentId());
        return updated > 0;
    }

    private static String statusName(int status) {
        return switch (status) {
            case 0 -> "Open";
            case 1 -> "Booked";
            case 2 -> "Rejected";
            case 3 -> "Expired";
            default -> "";
        };
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value.trim(), REQUEST_DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException("Invalid date format. Expected dd/MM/yyyy.");
        }
    }

    private static String isoDay(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().toLocalDate().toString();
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
