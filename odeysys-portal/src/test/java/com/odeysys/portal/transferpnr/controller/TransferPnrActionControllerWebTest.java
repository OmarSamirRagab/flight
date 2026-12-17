package com.odeysys.portal.transferpnr.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TransferPnrActionController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.portal.transfer-pnr.enabled=true"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class TransferPnrActionControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    TransferPnrService service;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    com.odeysys.common.flight.repository.PayAfterHoldQuoteStore quotes;

    @MockitoBean
    com.odeysys.portal.booking.service.TransferPnrPortalService portalService;

    MockHttpSession session;

    @BeforeEach
    void setUp() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(user.getLastModifiedPassTime()).thenReturn(PASSWORD_CHANGED);
        when(userRepository.findById(7)).thenReturn(Optional.of(user));
        session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, PortalSessionUser.builder().userId(7).userType(3)
                .agencyCode("AGN1").branchCode("BR1").transferPnr(true).products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void sendAnswersTheLegacyMessage() throws Exception {
        when(service.send(argThat(c -> c.userId() == 7 && "AGN1".equals(c.agencyCode())), eq("ABC123"), eq("AGN1"),
                eq("AGN2"))).thenReturn("Transfer PNR successfully processed to agency: AGN2");
        mvc.perform(post("/v2/transfer-pnr/send").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pnr\":\"ABC123\",\"fromAgency\":\"AGN1\",\"toAgency\":\"agn2\"}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"message\":\"Transfer PNR successfully processed to agency: AGN2\"}",
                        true));
    }

    @Test
    void aBadAgencyCodeIsRefusedBeforeTheService() throws Exception {
        mvc.perform(post("/v2/transfer-pnr/send").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pnr\":\"ABC123\",\"fromAgency\":\"agn1\",\"toAgency\":\"AGN2\"}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).send(any(), anyString(), anyString(), anyString());
    }

    @Test
    void updateRequestStatusReadsTheNumberAndClearsTheShownPrice() throws Exception {
        when(service.updateStatus(any(), eq("ABC123"), eq(2)))
                .thenReturn("Transfer pnr request status updated successfully");
        mvc.perform(patch("/v2/transfer-pnr/update-request-status").session(session).header("FlightToken", "QTOK")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":2,\"pnr\":\"ABC123\"}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"message\":\"Transfer pnr request status updated successfully\"}",
                        true));
        verify(quotes).use("QTOK", "AGN1", 7);
        mvc.perform(patch("/v2/transfer-pnr/update-request-status").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\",\"pnr\":\"ABC123\"}"))
                .andExpect(status().isOk());
        verify(service).updateStatus(any(), eq("ABC123"), eq(3));
    }

    @Test
    void processMakeTransferPnrReadsTheTokenAndAnswersLikeBookAndPay() throws Exception {
        when(portalService.pay(any(), argThat(c -> c != null && "AGN1".equals(c.agencyCode())), eq("TTOK"),
                eq(new com.odeysys.portal.transferpnr.dto.PayTransferRequest(
                        new com.odeysys.portal.booking.dto.BookAndPayRequest.PaymentChoice(2, 0.0), null, null)),
                any())).thenReturn(new com.odeysys.portal.booking.dto.BookAndPayResponse("ORD", "REF",
                "redirect:/flight/bookingConfirmation", null));
        mvc.perform(post("/v2/transfer-pnr/process-make-transfer-pnr").session(session).header("FlightToken", "TTOK")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":{\"id\":2,\"paymentMethod\":\"Wallet\",\"surCharge\":0.0}}"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"orderId\":\"ORD\",\"bookingReference\":\"REF\",\"redirectUrl\":"
                        + "\"redirect:/flight/bookingConfirmation\",\"paymentMethodResponse\":null}"));
    }

    @Nested
    @TestPropertySource(properties = "odeysys.portal.transfer-pnr.enabled=false")
    class SwitchedOff {

        @Test
        void theEndpointsDoNotExist() throws Exception {
            mvc.perform(post("/v2/transfer-pnr/send").session(session).contentType(MediaType.APPLICATION_JSON)
                    .content("{}")).andExpect(status().isNotFound());
            mvc.perform(patch("/v2/transfer-pnr/update-request-status").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
            mvc.perform(post("/v2/transfer-pnr/process-make-transfer-pnr").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        }
    }
}
