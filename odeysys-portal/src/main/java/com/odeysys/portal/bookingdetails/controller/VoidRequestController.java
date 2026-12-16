package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.VoidTicketResponse;
import com.odeysys.common.bookingdetails.service.RefundAccess;
import com.odeysys.common.bookingdetails.service.VoidTicketService;
import com.odeysys.common.json.StrictIntegerDeserializer;
import com.odeysys.common.web.CorrelationIdFilter;
import com.odeysys.portal.auth.model.PortalSessionUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.util.List;

/**
 * Request Void: voids tickets at the supplier and credits the wallet, so it has its own switch, off by default. Same
 * path as legacy {@code BookingDetailsControllerV2.voidTicket}.
 */
@RestController
@RequestMapping("/v2/bookingDetails2")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.void-request.enabled", havingValue = "true")
public class VoidRequestController {

    private final VoidTicketService voids;

    /** Legacy {@code VoidTicketRequest}; {@code flightId} is {@code TT_TS_FLIGHT_BOOK.ID}. */
    public record VoidRequest(
            @NotNull(message = "Flight ID is required.")
            @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer flightId,
            @NotEmpty(message = "Select at least one passenger to void.")
            @JsonDeserialize(contentUsing = StrictIntegerDeserializer.class)
            List<@NotNull(message = "Passenger ID is required for each selected passenger.") Integer> passengerNos) {}

    @PostMapping("/void-request")
    public VoidTicketResponse voidTickets(@AuthenticationPrincipal PortalSessionUser user,
                                          @Valid @RequestBody VoidRequest request) {
        return voids.voidTickets(request.flightId(), request.passengerNos(), agent(user));
    }

    static RefundAccess.Agent agent(PortalSessionUser user) {
        return new RefundAccess.Agent(user.getUserId(), user.getUserAlias(), user.getAgencyCode(),
                MDC.get(CorrelationIdFilter.MDC_KEY));
    }
}
