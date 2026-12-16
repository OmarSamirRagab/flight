package com.odeysys.portal.quotation.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quotation.dto.QuotationPax;
import com.odeysys.portal.quotation.service.QuotationPaxService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Quotation endpoints; same paths as legacy {@code QuotationControllerV2}. */
@RestController
@RequestMapping("/v2/quotation")
@RequiredArgsConstructor
public class QuotationController {

    private final QuotationPaxService paxService;

    @GetMapping("/get-all-passengers")
    public List<QuotationPax> allPassengers(@AuthenticationPrincipal PortalSessionUser user,
                                            @RequestParam(required = false) String keyword) {
        return paxService.allPassengers(user, keyword);
    }

    @PostMapping("/validate-passenger")
    public boolean validatePassenger(@AuthenticationPrincipal PortalSessionUser user,
                                     @RequestBody(required = false) QuotationPax pax) {
        return paxService.validate(user, pax);
    }
}
