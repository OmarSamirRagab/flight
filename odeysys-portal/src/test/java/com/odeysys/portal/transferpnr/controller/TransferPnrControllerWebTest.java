package com.odeysys.portal.transferpnr.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.service.TransferPnrPortalService;
import com.odeysys.portal.config.SecurityConfig;
import com.odeysys.portal.transferpnr.dto.TransferPnrViewResponse;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TransferPnrController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class TransferPnrControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TransferPnrService service;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private TransferPnrPortalService portalService;

    private MockHttpSession session;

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
    void pnrAgencyDetailsAnswersTheAgencyCode() throws Exception {
        when(service.pnrAgency(argThat(c -> c.transferAllowed() && "AGN1".equals(c.agencyCode())), eq("ABC123")))
                .thenReturn("AGN1");
        mvc.perform(post("/v2/transfer-pnr/get-pnr-agency-details").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pnr\":\"ABC123\"}"))
                .andExpect(status().isOk()).andExpect(content().json("{\"agencyCode\":\"AGN1\"}", true));
    }

    @Test
    void aRefusedPnrIsAConflictWithTheMessageOnly() throws Exception {
        when(service.pnrAgency(any(), eq("ABC123"))).thenThrow(LegacyMessageException.conflict("PNR not found"));
        mvc.perform(post("/v2/transfer-pnr/get-pnr-agency-details").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pnr\":\"ABC123\"}"))
                .andExpect(status().isConflict()).andExpect(content().json("{\"message\":\"PNR not found\"}", true));
    }

    @Test
    void aBadPnrIsRefusedBeforeTheService() throws Exception {
        mvc.perform(post("/v2/transfer-pnr/get-pnr-agency-details").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pnr\":\"AB-1\"}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).pnrAgency(any(), anyString());
    }

    @Test
    void checkTargetAgencyUpperCasesTheCodeAndAnswersAnEmptyOk() throws Exception {
        mvc.perform(post("/v2/transfer-pnr/check-target-agency").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"targetAgencyCode\":\"agn2\"}"))
                .andExpect(status().isOk()).andExpect(content().string(""));
        verify(service).checkTargetAgency(any(), eq("AGN2"));
    }

    @Test
    void anAgencyWithoutTheOptionGets401() throws Exception {
        doThrow(new LegacyErrorModelException(401, "Not authorized")).when(service).checkTargetAgency(any(), any());
        mvc.perform(post("/v2/transfer-pnr/check-target-agency").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"targetAgencyCode\":\"AGN2\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theTransferRequestAnswersTheLegacyFields() throws Exception {
        when(portalService.view(any(), argThat(c -> "AGN1".equals(c.agencyCode())), eq("ABC123"))).thenReturn(
                new TransferPnrViewResponse(null, true, "QTOK", "AGN1", "AGN2", "2026-12-01 10:00:00.0",
                        new Money(new BigDecimal("141"), "EGP"), null));
        mvc.perform(post("/v2/transfer-pnr/get-pnr-transfer-request").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pnr\":\"ABC123\"}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"requestOwner\":true,\"flightToken\":\"QTOK\",\"fromAgency\":\"AGN1\","
                        + "\"toAgency\":\"AGN2\",\"transferDate\":\"2026-12-01 10:00:00.0\","
                        + "\"totalPrice\":{\"amount\":141,\"currency\":\"EGP\"}}"));
    }
}
