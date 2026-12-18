package com.odeysys.admin.logindetails.service;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.logindetails.dto.LoginDetails;
import com.odeysys.admin.logindetails.dto.LoginDetailsRequest;
import com.odeysys.admin.logindetails.repository.LoginDetailsRepository;
import com.odeysys.admin.logindetails.repository.LoginDetailsRepository.Filter;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;

/**
 * When the agents logged in to the portal (legacy {@code AgentLoginDetailsAppServiceImpl}), for the agencies of the user's
 * branches.
 */
@Service
@RequiredArgsConstructor
public class LoginDetailsService {

    private static final int TODAY = 0;
    private static final int SUMMARY = 0;
    private static final int DEFAULT_SIZE = 10;
    /** An .xls sheet ends at row 65536. */
    private static final int MAX_SHEET_ROWS = 65_000;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM/dd/yyyy");

    private final LoginDetailsRepository repository;

    /** Pages count from 1; the first one, of 10 rows, when not given. */
    public PaginatedResponse<LoginDetails> search(AdminSessionUser user, LoginDetailsRequest request) {
        Filter filter = filter(user, request);
        Page page = Page.of(request.page() == null || request.page() < 1 ? 1 : request.page(),
                request.size() == null || request.size() < 1 ? DEFAULT_SIZE : request.size());
        return request.type() == SUMMARY
                ? new PaginatedResponse<>(repository.findAgents(filter, page), repository.countAgents(filter))
                : new PaginatedResponse<>(repository.findLogins(filter, page), repository.countLogins(filter));
    }

    /** Every match; 400 when they do not fit in one sheet. */
    public LegacyXls excel(AdminSessionUser user, LoginDetailsRequest request) {
        Filter filter = filter(user, request);
        boolean summary = request.type() == SUMMARY;
        Page page = Page.of(1, MAX_SHEET_ROWS + 1);
        List<LoginDetails> rows = summary ? repository.findAgents(filter, page) : repository.findLogins(filter, page);
        if (rows.size() > MAX_SHEET_ROWS) {
            throw new BadRequestException("More than " + MAX_SHEET_ROWS + " rows. Please choose a shorter period.");
        }
        LegacyXls xls = new LegacyXls(summary ? "Agent Login Summary Report" : "Agent Login Detailed Report", 25)
                .blankRow().mergedTitle(1, 3, "ALL AGENT LOGIN DETAILS DOWNLOAD AT " + LocalDateTime.now()).blankRow();
        if (summary) {
            xls.header(List.of("Agency Name", "Agency Code", "Agency Staff", "No of Logins"));
            rows.forEach(row -> xls.row(List.of(row.agencyName(), row.agencyCode(), row.agencyStaff(),
                    row.noOfLogin().toString())));
        } else {
            xls.header(List.of("Agency Name", "Agency Code", "Agency Staff", "Login Date", "Login Time", "IP Address"));
            rows.forEach(row -> xls.row(List.of(row.agencyName(), row.agencyCode(), row.agencyStaff(), row.loginDate(),
                    row.loginTime(), row.ipAddress() == null ? "" : row.ipAddress())));
        }
        return xls;
    }

    public static String fileName(LoginDetailsRequest request) {
        return request.type() == SUMMARY ? "Agent_Login_Summary_Report.xls" : "Agent_Login_Detailed_Report.xls";
    }

    private static Filter filter(AdminSessionUser user, LoginDetailsRequest request) {
        LocalDate today = LocalDate.now();
        boolean onlyToday = request.duration() == TODAY;
        return new Filter(ids(request.agencyIds(), request.allAgenciesSelected()), ids(request.agentIds(), request.allAgentsSelected()),
                onlyToday ? today : day(request.startDate(), "startDate"), onlyToday ? today : day(request.endDate(), "endDate"),
                AgencyScope.of(user));
    }

    private static List<Integer> ids(List<Integer> ids, boolean all) {
        return ids == null || all ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
    }

    private static LocalDate day(String value, String field) {
        try {
            return LocalDate.parse(value == null ? "" : value.trim(), DAY);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(field + " should be a date like 12/31/2026 (MM/dd/yyyy)");
        }
    }
}
