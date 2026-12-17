package com.odeysys.portal.quote.controller;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quote.dto.MyQuote;
import com.odeysys.portal.quote.dto.QuoteSearch;
import com.odeysys.portal.quote.service.MyQuotesService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /v2/booking/myQuotes} (legacy {@code MyQuotesController}): the agency's saved quotes, one page when
 * {@code page} and {@code size} are given, all otherwise (as legacy).
 */
@RestController
@RequiredArgsConstructor
public class MyQuotesController {

    private final MyQuotesService service;

    @PostMapping("/v2/booking/myQuotes")
    public PaginatedResponse<MyQuote> search(@AuthenticationPrincipal PortalSessionUser user,
                                             @RequestBody QuoteSearch search,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size) {
        return service.search(user, search, page, size);
    }
}
