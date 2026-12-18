package com.odeysys.admin.quote.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.quote.dto.MyQuote;
import com.odeysys.admin.quote.dto.MyQuotesRequest;
import com.odeysys.admin.quote.dto.RejectQuoteRequest;
import com.odeysys.admin.quote.service.MyQuotesService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saved quotes; same paths and bodies as legacy admin {@code MyQuotesController}. Its {@code getPortalSession}, which
 * prepares booking a saved flight for an agency, belongs to the booking pages and is not ported.
 */
@RestController
@RequestMapping("/Admin2/booking")
@RequiredArgsConstructor
public class MyQuotesController {

    private final MyQuotesService myQuotes;

    @PostMapping("/myQuotes")
    public PaginatedResponse<MyQuote> search(@AuthenticationPrincipal AdminSessionUser user,
                                             @RequestBody @Valid MyQuotesRequest request,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size) {
        return myQuotes.search(user, request, page, size);
    }

    /** Every match; page and size are accepted and ignored. */
    @PostMapping("/downloadMyQuotes")
    public void excel(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid MyQuotesRequest request,
                      HttpServletResponse response) {
        myQuotes.excel(user, request).writeTo(response, "Quote_Report.xls");
    }

    /** Answers {@code true}, as legacy. */
    @PatchMapping("/rejectMyQuotesStatus/{quotesNo}")
    public boolean reject(@AuthenticationPrincipal AdminSessionUser user, @PathVariable String quotesNo,
                          @RequestBody @Valid RejectQuoteRequest request) {
        myQuotes.reject(user, quotesNo, request);
        return true;
    }
}
