package com.odeysys.admin.report.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.TotalDueRequest;
import com.odeysys.admin.report.dto.TotalDueRow;
import com.odeysys.admin.report.service.TotalDueService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The admin reports; same paths and bodies as legacy {@code ReportsControllerV2}. */
@RestController
@RequestMapping("/Admin2/reports")
@RequiredArgsConstructor
public class ReportController {

    private final TotalDueService totalDue;

    @PostMapping("/total-due-report")
    public PaginatedResponse<TotalDueRow> totalDue(@AuthenticationPrincipal AdminSessionUser user,
                                                   @RequestBody @Valid TotalDueRequest request,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        return totalDue.search(user, request, page, size);
    }

    /** The page and size the frontend sends are ignored: the file holds every row, as legacy. */
    @PostMapping("/download-totalDueReportExcel")
    public void totalDueExcel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid TotalDueRequest request,
                              HttpServletResponse response) {
        totalDue.excel(user, request).writeTo(response, "Total Due Report.xls");
    }
}
