package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.PayAfterHoldFareConfirmResponse;
import com.odeysys.portal.booking.dto.PayAfterHoldRequest;
import com.odeysys.portal.booking.service.PayAfterHoldPortalService;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PayAfterHoldController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.portal.pay-after-hold.enabled=true"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class PayAfterHoldControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PayAfterHoldPortalService service;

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
    void fareConfirmAnswersTheLegacyShape() throws Exception {
        Money money = new Money(new BigDecimal("133"), "EGP");
        when(service.fareConfirm(any(), eq(new PayAfterHoldRequest(200L, null, null, null)))).thenReturn(
                new PayAfterHoldFareConfirmResponse(money, money, 2, null, null, "QTOK",
                        new Money(new BigDecimal("121.00"), "EGP")));
        mvc.perform(post("/v2/bookingDetails2/fare-confirm-for-pay-after-hold").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"flightId\":200}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"oldPrice\":{\"amount\":133,\"currency\":\"EGP\"},\"fareStatus\":2,"
                        + "\"flightToken\":\"QTOK\",\"totalAmountAfterHold\":{\"amount\":121.00,\"currency\":\"EGP\"}}"));
    }

    @Test
    void payReadsTheTokenAndTheFrontendBody() throws Exception {
        when(service.pay(any(), eq("QTOK"), eq(new PayAfterHoldRequest(200L,
                new BookAndPayRequest.PaymentChoice(2, 0.0), null, null)), any()))
                .thenReturn(new BookAndPayResponse("ORD", "REF", "redirect:/flight/bookingConfirmation", null));
        mvc.perform(post("/v2/bookingDetails2/pay-after-hold").session(session).header("FlightToken", "QTOK")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flightId\":200,\"paymentMethod\":{\"id\":2,\"paymentMethod\":\"Wallet\","
                                + "\"surCharge\":0.0}}"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"orderId\":\"ORD\",\"bookingReference\":\"REF\",\"redirectUrl\":"
                        + "\"redirect:/flight/bookingConfirmation\",\"paymentMethodResponse\":null}"));
    }

    @Nested
    @TestPropertySource(properties = "odeysys.portal.pay-after-hold.enabled=false")
    class SwitchedOff {

        @Test
        void theEndpointsDoNotExist() throws Exception {
            mvc.perform(post("/v2/bookingDetails2/fare-confirm-for-pay-after-hold").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
            mvc.perform(post("/v2/bookingDetails2/pay-after-hold").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        }
    }
}
