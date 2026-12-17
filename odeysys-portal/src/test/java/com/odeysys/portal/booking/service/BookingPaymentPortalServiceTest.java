package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.config.WebProperties;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.service.BookAndPayService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BankConfirmRequest;
import com.odeysys.portal.booking.dto.BankConfirmResponse;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.PassengerData;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookingPaymentPortalServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final PortalSessionUser USER = PortalSessionUser.builder().userId(7).userType(3).agencyCode("AGN1")
            .agencyCurrency("EGP").agentId("11").branchId("12").bookingFrom(1).roundUpStatus(1).actualDecimalCount(2)
            .products(List.of()).build();

    private PaymentModePolicy paymentModes;
    private BookAndPayService bookAndPay;
    private BookingPaymentEngine engine;
    private SelectedExtrasService extrasService;
    private BookingPaymentPortalService service;

    @BeforeEach
    void setUp() {
        PassengerDetailsPortalService passengerDetails = mock(PassengerDetailsPortalService.class);
        when(passengerDetails.load(any(), any())).thenReturn(mock(ConfirmedFlight.class));
        HoldBookingPortalService holdBooking = mock(HoldBookingPortalService.class);
        when(holdBooking.agent(USER)).thenReturn(new BookingAgent(7, "AGN1", "Best", "BR1", "Main", "11", "12", "67",
                "a@x.com", 11, 12, "corr", "ODY", "node1"));
        paymentModes = mock(PaymentModePolicy.class);
        bookAndPay = mock(BookAndPayService.class);
        when(bookAndPay.bookAndPay(any())).thenReturn(new BookAndPayService.Placed("ORD", "REF", "ODY-TR1", null));
        engine = mock(BookingPaymentEngine.class);
        extrasService = mock(SelectedExtrasService.class);
        when(extrasService.forBooking(any(), any(), any())).thenReturn(SelectedExtras.NONE);
        WebProperties web = mock(WebProperties.class);
        when(web.allowedOrigins()).thenReturn(List.of("https://portal.example"));
        service = new BookingPaymentPortalService(passengerDetails, holdBooking, paymentModes, bookAndPay, engine,
                web, extrasService);
    }

    private static BookAndPayRequest request(Integer mode, Double shown, String returnUrl, String cancelUrl) {
        return new BookAndPayRequest(new BookAndPayRequest.PaymentChoice(mode, shown), true,
                List.of(mock(PassengerData.class)), returnUrl, cancelUrl);
    }

    private BookAndPayService.Request sent() {
        ArgumentCaptor<BookAndPayService.Request> request = ArgumentCaptor.forClass(BookAndPayService.Request.class);
        verify(bookAndPay).bookAndPay(request.capture());
        return request.getValue();
    }

    @Test
    void theBankChargeIsTheServersAndTheShownOneIsOnlyCompared() {
        when(paymentModes.chargePercent(USER, 14, 99.0)).thenReturn(2.5);
        service.bookAndPay(USER, " TOK ", request(14, 99.0, "https://evil.example", null), "sess");
        BookAndPayService.Request request = sent();
        assertThat(request.surchargePercent()).isEqualByComparingTo("2.5");
        assertThat(request.mode()).isEqualTo(PaymentMode.BANQUE_MISR);
        assertThat(request.token()).isEqualTo("TOK");
        assertThat(request.returnUrl()).isNull();
        assertThat(request.payer().organization()).isEqualTo("AGN1");
        assertThat(request.payer().sessionId()).isEqualTo("sess");
        verify(paymentModes).requireAllowed(USER, 14, false);
    }

    @Test
    void aMissingShownChargeCountsAsZeroSoNobodyPaysAnUnseenCharge() {
        service.bookAndPay(USER, "TOK", request(14, null, null, null), "sess");
        verify(paymentModes).chargePercent(USER, 14, 0.0);
    }

    @Test
    void cashAndUnknownMethodsAreRefused() {
        for (Integer mode : new Integer[]{1, 3, 4, 99, null}) {
            assertThatThrownBy(() -> service.bookAndPay(USER, "TOK", request(mode, 0.0, null, null), "sess"))
                    .isInstanceOf(BadRequestException.class);
        }
        verify(bookAndPay, never()).bookAndPay(any());
    }

    @Test
    void creditAgricoleNeedsAReturnPageOfTheFrontend() {
        for (String url : new String[]{null, "https://evil.example/pay", "https://portal.example.evil/pay",
                "https://portal.example@evil.example/", "javascript:alert(1)", "not a url"}) {
            assertThatThrownBy(() -> service.bookAndPay(USER, "TOK", request(16, 2.0, url, null), "sess"))
                    .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        }
        service.bookAndPay(USER, "TOK", request(16, 2.0, "https://portal.example/pay", "https://evil.example"),
                "sess");
        assertThat(sent().returnUrl()).isEqualTo("https://portal.example/pay");
        assertThat(sent().cancelUrl()).isNull();
    }

    @Test
    void passengersAreRequired() {
        assertThatThrownBy(() -> service.bookAndPay(USER, "TOK", null, "sess"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void theWalletAnswerHasTheLegacyShape() {
        BookAndPayResponse response = service.bookAndPay(USER, "TOK", request(2, 0.0, null, null), "sess");
        assertThat(JSON.writeValueAsString(response)).isEqualTo("{\"orderId\":\"ORD\",\"bookingReference\":\"REF\","
                + "\"redirectUrl\":\"redirect:/flight/bookingConfirmation\",\"paymentMethodResponse\":null}");
    }

    @Test
    void theBankAnswersHaveTheLegacyShapeWithoutTheProof() {
        BankGateway.Session session = new BankGateway.Session("M1", "S1", "proof", "112.50",
                "https://bank/static/checkout/checkout.min.js");
        assertThat(JSON.writeValueAsString(BookingPaymentPortalService.response("ORD", "REF", "ODY-TR1", "EGP",
                PaymentMode.BANQUE_MISR, session))).isEqualTo("{\"orderId\":\"ORD\",\"bookingReference\":\"REF\","
                + "\"redirectUrl\":\"redirect:/flight/paymentForm\",\"paymentMethodResponse\":{\"bankMisrResponse\":"
                + "{\"merchantName\":\"M1\",\"sessionId\":\"S1\",\"orderId\":\"ORD\",\"transactionId\":\"ODY-TR1\","
                + "\"currency\":\"EGP\",\"paymentAmount\":\"112.5\"},\"bankGatewayResponse\":null}}");
        assertThat(JSON.writeValueAsString(BookingPaymentPortalService.response("ORD", "REF", "ODY-TR1", "EGP",
                PaymentMode.CREDIT_AGRICOLE, session))).contains("\"bankMisrResponse\":null,\"bankGatewayResponse\":"
                + "{\"paymentMode\":16,\"pgName\":\"CREDIT AGRICOLE\",\"merchant\":\"M1\",\"sessionId\":\"S1\","
                + "\"orderId\":\"ORD\",\"transactionId\":\"ODY-TR1\",\"currency\":\"EGP\",\"amount\":\"112.50\","
                + "\"checkoutScriptUrl\":\"https://bank/static/checkout/checkout.min.js\"}").doesNotContain("proof");
    }

    @Test
    void theConfirmationPassesOnlyTheTransactionAndTheProof() {
        when(engine.confirmBankPayment(any(), eq("ODY-TR1"), eq("proof"), eq("BANQUE MISR")))
                .thenReturn(new BookingPaymentEngine.BankConfirmation("ORD", "REF", null));
        assertThat(service.confirm(USER, new BankConfirmRequest("ODY-TR1", "proof", "v1", "BANQUE MISR"), "sess"))
                .isEqualTo(new BankConfirmResponse("ORD", "REF"));
        assertThatThrownBy(() -> service.confirm(USER, null, "sess")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void invalidExtrasRefuseTheRequestBeforeAnyPayment() {
        when(extrasService.forBooking(any(), any(), any())).thenThrow(new LegacyErrorModelException(400, "changed"));
        assertThatThrownBy(() -> service.bookAndPay(USER, "TOK", request(2, 0.0, null, null), "sess"))
                .isInstanceOf(LegacyErrorModelException.class);
        verify(bookAndPay, never()).bookAndPay(any());
    }
}
