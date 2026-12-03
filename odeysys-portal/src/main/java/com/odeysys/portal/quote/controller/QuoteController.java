package com.odeysys.portal.quote.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quote.dto.QuoteSearch;
import com.odeysys.portal.quote.dto.RejectRequest;
import com.odeysys.portal.quote.service.QuoteService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saved quotes: the spreadsheet download and rejecting a quote; same paths as legacy {@code MyQuotesController}.
 * The quotes list itself ({@code POST /v2/booking/myQuotes}) shows the saved flight options, which legacy stored as
 * Java-serialized objects; it is ported with the flight slice. Filters are bound parameters and both endpoints are
 * limited to the caller's agency (legacy let anyone reject any quote).
 */
@RestController
@RequiredArgsConstructor
public class QuoteController {

    private final QuoteService service;

    @PostMapping("/v2/booking/downloadMyQuotes")
    public void download(@AuthenticationPrincipal PortalSessionUser user, @RequestBody QuoteSearch search,
                         HttpServletResponse response) {
        service.download(user, search).writeTo(response, "Quote_Report.xls");
    }

    /** Legacy answers a bare boolean; false when the quote is not the agency's. */
    @PatchMapping("/v2/booking/rejectMyQuotesStatus/{quotesNo}")
    public boolean reject(@AuthenticationPrincipal PortalSessionUser user, @PathVariable String quotesNo,
                          @RequestBody @Valid RejectRequest request) {
        return service.reject(user, quotesNo, request);
    }
}
