package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.ActionResponse;
import com.odeysys.common.bookingdetails.service.SupplierRecordService;
import com.odeysys.common.json.StrictIntegerDeserializer;
import com.odeysys.portal.auth.model.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

/** Legacy {@code BookingDetailsControllerV2.releasePnr}: cancels the PNR at the supplier, so it has its own switch. */
@RestController
@RequestMapping("/v2/bookingDetails2")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.release-pnr.enabled", havingValue = "true")
public class ReleasePnrController {

    private final SupplierRecordService service;

    /** @param flightId {@code TT_TS_FLIGHT_BOOK.ID} */
    public record ReleaseRequest(@JsonDeserialize(using = StrictIntegerDeserializer.class) Integer flightId) {}

    @PostMapping("/releasePnr")
    public ActionResponse releasePnr(@AuthenticationPrincipal PortalSessionUser user,
                                     @RequestBody ReleaseRequest request) {
        return service.release(request.flightId(), new SupplierRecordService.Agent(user.getUserId(),
                user.getUserAlias(), user.getAgentType(), user.getAgencyCode(), number(user.getAgencyId()),
                number(user.getBranchId())));
    }

    private static Integer number(String value) {
        try {
            return value == null ? null : Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
