package com.odeysys.admin.topup.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.EnumValueRepository.EnumValue;
import com.odeysys.admin.topup.dto.AddTopUpRequest;
import com.odeysys.admin.topup.dto.CheckPaymentRequest;
import com.odeysys.admin.topup.dto.PaymentStatus;
import com.odeysys.admin.topup.dto.TopUpActionRequest;
import com.odeysys.admin.topup.dto.TopUpMessage;
import com.odeysys.admin.topup.dto.TopUpRow;
import com.odeysys.admin.topup.dto.TopUpSearchRequest;
import com.odeysys.admin.topup.model.TopUpPaymentType;
import com.odeysys.admin.topup.service.AddTopUpService;
import com.odeysys.admin.topup.service.TopUpApprovalService;
import com.odeysys.admin.topup.service.TopUpPaymentCheckService;
import com.odeysys.admin.topup.service.TopUpSearchService;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Top-ups of agencies and branches; same paths and bodies as legacy {@code TopUpController}. */
@RestController
@RequestMapping("/Admin2/topup")
@RequiredArgsConstructor
public class TopUpController {

    private final TopUpSearchService searchService;
    private final TopUpApprovalService approvalService;
    private final AddTopUpService addService;
    private final TopUpPaymentCheckService checkService;

    /** A cash top-up for an agency or a branch, sent for approval. */
    @PostMapping
    public TopUpMessage add(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid AddTopUpRequest request,
                            HttpSession session) {
        return addService.add(user, request, session.getId());
    }

    @PostMapping("/search")
    public PaginatedResponse<TopUpRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                              @RequestBody @Valid TopUpSearchRequest request,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        return searchService.search(user, request, page, size);
    }

    @PostMapping("/downloadSearchResult")
    public void download(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid TopUpSearchRequest request,
                         HttpServletResponse response) {
        searchService.excel(user, request).writeTo(response, "AgencyCreditLimit.xls");
    }

    @GetMapping("/payment-methods")
    public List<TopUpPaymentType> paymentTypes() {
        return TopUpPaymentType.choices();
    }

    @GetMapping("/status-list")
    public List<EnumValue> statuses() {
        return searchService.statuses();
    }

    @PutMapping("/action")
    public TopUpMessage decide(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid TopUpActionRequest request) {
        return approvalService.decide(user, request);
    }

    /** Asks Fawry whether a pending payment was made, and records it when it was. */
    @PostMapping("/check-status")
    public PaymentStatus check(@AuthenticationPrincipal AdminSessionUser user, @RequestBody @Valid CheckPaymentRequest request) {
        return checkService.check(user, request);
    }
}
