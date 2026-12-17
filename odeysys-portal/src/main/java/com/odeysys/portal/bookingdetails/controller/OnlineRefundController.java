package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.CancelAndRefundResponse;
import com.odeysys.common.bookingdetails.dto.RefundQuoteResponse;
import com.odeysys.common.bookingdetails.service.OnlineRefundService;
import com.odeysys.common.json.StrictIntegerDeserializer;
import com.odeysys.portal.auth.model.PortalSessionUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.util.List;

/** Online refund, behind its own switch, off by default. Same paths as legacy {@code BookingDetailsControllerV2}. */
@RestController
@RequestMapping("/v2/bookingDetails2")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.online-refund.enabled", havingValue = "true")
public class OnlineRefundController {

    private final OnlineRefundService refunds;

    public record Passenger(@NotNull @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer passengerNo,
                            Integer passengerType) {}

    /** Legacy {@code QuoteTicketReq}. */
    public record QuoteRequest(@NotNull @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer flightID,
                               @NotBlank String bookingRef, String orderId,
                               @NotEmpty List<@NotNull @Valid Passenger> passengers) {}

    /** The status the quote carries is the HTTP status, as in legacy; an unknown one is 500. */
    @PostMapping("/quote/ticket")
    public ResponseEntity<RefundQuoteResponse> quote(@AuthenticationPrincipal PortalSessionUser user,
                                                     @Valid @RequestBody QuoteRequest request) {
        RefundQuoteResponse response = refunds.quote(request.flightID(), request.bookingRef(),
                passengerNos(request.passengers()), VoidRequestController.agent(user));
        HttpStatus status;
        try {
            status = HttpStatus.valueOf(Integer.parseInt(response.status()));
        } catch (IllegalArgumentException e) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return ResponseEntity.status(status).body(response);
    }

    /** Legacy {@code CancelAndRefundReq}; the transaction and PNR sent are not used, the booking's are. */
    public record RefundRequest(@NotNull @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer flightID,
                                @NotBlank String bookingRef, @NotBlank String refundToken, String transactionID,
                                String pnr, @NotBlank String orderId,
                                @NotEmpty List<@NotNull @Valid Passenger> passengers) {}

    @PostMapping("/cancel/refund")
    public CancelAndRefundResponse refund(@AuthenticationPrincipal PortalSessionUser user,
                                          @Valid @RequestBody RefundRequest request) {
        return refunds.refund(request.flightID(), request.bookingRef(), request.orderId(), request.refundToken(),
                passengerNos(request.passengers()), VoidRequestController.agent(user));
    }

    static List<Integer> passengerNos(List<Passenger> passengers) {
        return passengers.stream().map(Passenger::passengerNo).toList();
    }
}
