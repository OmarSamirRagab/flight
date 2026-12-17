package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.bookingdetails.service.SupplierRecordService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Legacy {@code BookingDetailsControllerV2.getTimeLimit}. The frontend also sends the supplier, credential, branch,
 * agency and creator; the saved booking knows them, so they are not read.
 */
@RestController
@RequiredArgsConstructor
public class TimeLimitController {

    private final SupplierRecordService service;

    /** The frontend calls it with a trailing slash, which Spring no longer matches by itself. */
    @GetMapping({"/v2/bookingDetails2/timeLimit", "/v2/bookingDetails2/timeLimit/"})
    public TimeLimitResponse timeLimit(@AuthenticationPrincipal PortalSessionUser user, @RequestParam String orderId,
                                       @RequestParam(required = false) String gdsPnr) {
        return service.timeLimit(orderId, gdsPnr, user.getAgencyCode());
    }
}
