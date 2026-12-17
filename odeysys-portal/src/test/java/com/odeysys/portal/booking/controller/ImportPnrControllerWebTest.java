package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.PayImportPnrRequest;
import com.odeysys.portal.booking.dto.SearchPnrRequest;
import com.odeysys.portal.booking.service.ImportPnrPortalService;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ImportPnrController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.portal.import-pnr.enabled=true"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class ImportPnrControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ImportPnrPortalService service;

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
    void searchPnrAnswersTheCleanConflict() throws Exception {
        when(service.search(any(), eq(new SearchPnrRequest("ABC123", 55))))
                .thenThrow(LegacyApiException.conflict("Import PNR is not available for Sabre yet."));
        mvc.perform(post("/v2/booking/search-pnr").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pnr\":\"ABC123\",\"pccId\":55}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Import PNR is not available for Sabre yet."));
    }

    @Test
    void pricingAndPayingReadTheFrontendTokenHeaders() throws Exception {
        when(service.pricing(any(), eq("PT"), eq(0))).thenThrow(ConfirmedFlightLoader.gone());
        when(service.pay(any(), eq("FT"), eq(new PayImportPnrRequest(new BookAndPayRequest.PaymentChoice(2, 0.0), 0, false,
                null, null)), any())).thenThrow(ConfirmedFlightLoader.gone());
        mvc.perform(post("/v2/booking/import-pnr-pricing?ticketingType=0").session(session).header("token", "PT")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isGone());
        mvc.perform(post("/v2/booking/pay-import-pnr").session(session).header("FlightToken", "FT")
                .contentType(MediaType.APPLICATION_JSON).content("{\"ticketingType\":0,\"paymentMethod\":{\"id\":2,\"paymentMethod\":\"Wallet\","
                        + "\"surCharge\":0}}")).andExpect(status().isGone());
    }

    @Nested
    @TestPropertySource(properties = "odeysys.portal.import-pnr.enabled=false")
    class SwitchedOff {

        @Test
        void theEndpointsDoNotExist() throws Exception {
            for (String path : List.of("search-pnr", "import-pnr-pricing", "pay-import-pnr")) {
                mvc.perform(post("/v2/booking/" + path).session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{}")).andExpect(status().isNotFound());
            }
        }
    }
}
