package com.odeysys.admin.report.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.PnrHistoryRequest;
import com.odeysys.admin.report.dto.PnrHistoryRow;
import com.odeysys.admin.report.service.PnrHistoryService;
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

/** The PNR import history report (legacy {@code ReportDashboard_v2Controller}). */
@RestController
@RequestMapping("/Admin2")
@RequiredArgsConstructor
public class PnrHistoryController {

    private final PnrHistoryService history;

    @PostMapping("/pnrHistoryReport")
    public PaginatedResponse<PnrHistoryRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                                   @RequestBody @Valid PnrHistoryRequest request,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        return history.search(user, request, page, size);
    }

    /** Every import; legacy's name ends in "Test" and is the one the frontend calls. */
    @PostMapping("/downloadPnrHistoryReportTest")
    public void download(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid PnrHistoryRequest request,
                         HttpServletResponse response) {
        history.excel(user, request).writeTo(response, "download.xls");
    }
}
