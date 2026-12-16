package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BankConfirmRequest;
import com.odeysys.portal.booking.dto.BankConfirmResponse;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.service.BookingPaymentPortalService;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = BookingPaymentController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.portal.booking-payment.enabled=true"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class BookingPaymentControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);
    private static final String BODY = """
            {"sendBookingConfirmationEmail":true,
             "paymentMethod":{"id":14,"paymentMethod":"BANQUE MISR","surCharge":2.0},
             "passengers":[{"sequence":1,"passengerType":1,"title":0,"name":{"firstName":"John","lastName":"Doe"},
                "phone":{"code":"20","number":1001234567},"nationality":"EG"}],
             "returnUrl":"https://portal.example/r","cancelUrl":null}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BookingPaymentPortalService service;

    @MockitoBean
    private UserRepository userRepository;

    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(user.getLastModifiedPassTime()).thenReturn(PASSWORD_CHANGED);
        when(userRepository.findById(7)).thenReturn(Optional.of(user));
        session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER,
                PortalSessionUser.builder().userId(7).agencyCode("AGN1").products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void readsTheFrontendBody() throws Exception {
        when(service.bookAndPay(any(), eq("TOK"), any(), any())).thenReturn(
                new BookAndPayResponse("ORD", "REF", "redirect:/flight/bookingConfirmation", null));
        mvc.perform(post("/v2/booking/book-and-pay").session(session).header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"orderId\":\"ORD\",\"bookingReference\":\"REF\",\"redirectUrl\":"
                        + "\"redirect:/flight/bookingConfirmation\",\"paymentMethodResponse\":null}"));
        ArgumentCaptor<BookAndPayRequest> request = ArgumentCaptor.forClass(BookAndPayRequest.class);
        verify(service).bookAndPay(any(), eq("TOK"), request.capture(), eq(session.getId()));
        assertThat(request.getValue().paymentMethod()).isEqualTo(new BookAndPayRequest.PaymentChoice(14, 2.0));
        assertThat(request.getValue().sendBookingConfirmationEmail()).isTrue();
        assertThat(request.getValue().passengers()).hasSize(1);
    }

    @Test
    void aFailedBankConfirmationIs409SoTheFrontendNeverSaysNotPaid() throws Exception {
        when(service.confirm(any(), any(), any())).thenThrow(
                new BookingFailedException("Your booking is being processed", "ORD", "REF"));
        mvc.perform(post("/v2/booking/bank/confirm").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict())
                .andExpect(content().json("{\"message\":\"Your booking is being processed\",\"orderId\":\"ORD\"}"));
    }

    @Test
    void confirmsWithTheFrontendBody() throws Exception {
        when(service.confirm(any(), eq(new BankConfirmRequest("ODY-TR1", "proof", "v1", "BANQUE MISR")), any()))
                .thenReturn(new BankConfirmResponse("ORD", "REF"));
        mvc.perform(post("/v2/booking/bank/confirm").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resultIndicator\":\"proof\",\"txnref\":\"ODY-TR1\",\"sessionVersion\":\"v1\","
                                + "\"pgName\":\"BANQUE MISR\"}"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"orderId\":\"ORD\",\"bookingReference\":\"REF\"}"));
    }

    @Nested
    @TestPropertySource(properties = "odeysys.portal.booking-payment.enabled=false")
    class SwitchedOff {

        @Test
        void theEndpointsDoNotExist() throws Exception {
            mvc.perform(post("/v2/booking/book-and-pay").session(session).header("FlightToken", "TOK")
                    .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isNotFound());
            mvc.perform(post("/v2/booking/bank/confirm").session(session).contentType(MediaType.APPLICATION_JSON)
                    .content("{}")).andExpect(status().isNotFound());
        }
    }
}
