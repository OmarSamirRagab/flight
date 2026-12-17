package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.RefundMoney;
import com.odeysys.common.bookingdetails.dto.VoidTicketResponse;
import com.odeysys.common.bookingdetails.service.RefundAccess.Agent;
import com.odeysys.common.bookingdetails.service.OnlineRefundService;
import com.odeysys.common.bookingdetails.dto.RefundQuoteResponse;
import com.odeysys.common.bookingdetails.dto.CancelAndRefundResponse;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = OnlineRefundController.class, properties = {
        "odeysys.portal.online-refund.enabled=true",
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class OnlineRefundControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private OnlineRefundService refunds;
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
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, PortalSessionUser.builder().userId(7).agentType(3)
                .userAlias("omar").agencyCode("AGN1").countryId("60").products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void quoteAnswersWithItsOwnStatus() throws Exception {
        when(refunds.quote(eq(5), eq("R1"), eq(List.of(1, 2)), any())).thenReturn(new RefundQuoteResponse(
                new RefundQuoteResponse.Quote("P", "REFUND", "tok", null, new RefundMoney(10, "AED"), null, null, null,
                        null, List.of(), null), null, "200", true));
        perform("/quote/ticket", "{\"flightID\":5,\"bookingRef\":\"R1\",\"orderId\":\"O1\",\"passengers\":"
                + "[{\"passengerNo\":1,\"passengerType\":0},{\"passengerNo\":2,\"passengerType\":1}]}")
                .andExpect(status().isOk())
                .andExpect(content().string("{\"quote\":{\"providerId\":\"P\",\"actionType\":\"REFUND\","
                        + "\"refundToken\":\"tok\",\"originalAmount\":null,\"moneyBackAmount\":{\"amount\":10.0,"
                        + "\"currency\":\"AED\"},\"cancellationPenalty\":null,\"discount\":null,"
                        + "\"cancellationCharge\":null,\"netRefundAmount\":null,\"passengerOriginalData\":[],"
                        + "\"expiresAt\":null},\"message\":null,\"status\":\"200\",\"success\":true}"));
        when(refunds.quote(eq(6), any(), any(), any())).thenReturn(new RefundQuoteResponse(null, "No", "409", false));
        perform("/quote/ticket", "{\"flightID\":6,\"bookingRef\":\"R1\",\"passengers\":[{\"passengerNo\":1}]}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("No"));
        perform("/quote/ticket", "{\"flightID\":6,\"bookingRef\":\"R1\",\"passengers\":[]}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void refundAnswersInTheLegacyShape() throws Exception {
        when(refunds.refund(eq(5), eq("R1"), eq("O1"), eq("tok"), eq(List.of(2)), any())).thenReturn(
                new CancelAndRefundResponse(new RefundMoney(99.5, "AED"), 6, null, 200, true));
        perform("/cancel/refund", "{\"flightID\":5,\"bookingRef\":\"R1\",\"refundToken\":\"tok\",\"transactionID\":"
                + "\"T\",\"pnr\":\"P\",\"orderId\":\"O1\",\"isPartialRefund\":true,\"passengers\":"
                + "[{\"passengerNo\":2,\"passengerType\":1,\"ticketNo\":\"1\"}]}")
                .andExpect(status().isOk())
                .andExpect(content().string("{\"amountProcessed\":{\"amount\":99.5,\"currency\":\"AED\"},"
                        + "\"autoRefundStatus\":6,\"message\":null,\"status\":200,\"success\":true}"));
        perform("/cancel/refund", "{\"flightID\":5,\"bookingRef\":\"R1\",\"orderId\":\"O1\",\"passengers\":"
                + "[{\"passengerNo\":2}]}").andExpect(status().isBadRequest());
    }

    private ResultActions perform(String path, String body) throws Exception {
        return mvc.perform(post("/v2/bookingDetails2" + path).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
