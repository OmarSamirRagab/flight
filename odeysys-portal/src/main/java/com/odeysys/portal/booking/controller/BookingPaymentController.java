package com.odeysys.portal.booking.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BankConfirmRequest;
import com.odeysys.portal.booking.dto.BankConfirmResponse;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.service.BookingPaymentPortalService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Book and pay, and the confirmation of a bank payment; same paths as legacy {@code BookingControllerV2.bookAndPay} and
 * {@code confirmBankPayment}. They charge money and issue tickets, so they are registered only with
 * {@code odeysys.portal.booking-payment.enabled=true}.
 */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.booking-payment.enabled", havingValue = "true")
public class BookingPaymentController {

    private final BookingPaymentPortalService service;

    @PostMapping("/book-and-pay")
    public BookAndPayResponse bookAndPay(@AuthenticationPrincipal PortalSessionUser user,
                                         @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                                 required = false) String flightToken,
                                         @RequestBody(required = false) BookAndPayRequest request,
                                         HttpSession session) {
        return service.bookAndPay(user, flightToken, request, session.getId());
    }

    @PostMapping("/bank/confirm")
    public BankConfirmResponse confirm(@AuthenticationPrincipal PortalSessionUser user,
                                       @RequestBody(required = false) BankConfirmRequest request,
                                       HttpSession session) {
        return service.confirm(user, request, session.getId());
    }
}
