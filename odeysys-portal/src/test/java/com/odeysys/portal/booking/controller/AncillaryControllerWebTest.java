package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.flight.service.BundleService;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.service.AncillaryPortalService;
import com.odeysys.portal.booking.service.PassengerDetailsPortalService;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AncillaryController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.flight.search.enabled=true"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class,
        AncillaryPortalService.class})
class AncillaryControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PassengerDetailsPortalService passengerDetails;
    @MockitoBean
    private BundleService bundleService;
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
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, PortalSessionUser.builder().userId(7).agencyCode("AGN1")
                .agentId("11").branchId("12").agencyCurrency("EGP").products(List.of(new PortalSessionUser.Product(
                        SupplierAccountRepository.FLIGHT_PRODUCT_ID, "FL"))).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void bundlesHaveTheLegacyShape() throws Exception {
        ConfirmedFlight flight = mock(ConfirmedFlight.class);
        when(passengerDetails.load(any(), eq("TOK"))).thenReturn(flight);
        ServiceQuote.BundleMeta meta = new ServiceQuote.BundleMeta(100.5, 10, 1, 0, 0, 0, 0, 0, 0, "A", "Plus", "CAI",
                "JED", List.of("Bag"), "J1", 99, "sig");
        when(bundleService.bundles(any(), eq("TOK"), eq(flight))).thenReturn(new ServiceQuote.Bundles(
                List.of(new ServiceQuote.BundleDirection("CAI", "JED", List.of(new ServiceQuote.BundleOption("Plus",
                        100.5, 0, 0, List.of("Bag"), meta)))), List.of()));

        mvc.perform(get("/v2/booking/bundles").session(session).header("FlightToken", "TOK"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"bundles\":{\"onwardJourney\":[{\"origin\":\"CAI\","
                        + "\"destination\":\"JED\",\"options\":[{\"bundleName\":\"Plus\",\"adultTotalPrice\":100.5,"
                        + "\"childTotalPrice\":0.0,\"infantTotalPrice\":0.0,\"includedServices\":[\"Bag\"],"
                        + "\"bundleMetaData\":{\"adultTotalPrice\":100.5,\"adultTotalTax\":10.0,\"adultFeePrice\":1.0,"
                        + "\"childTotalPrice\":0.0,\"childTotalTax\":0.0,\"childFeePrice\":0.0,"
                        + "\"infantTotalPrice\":0.0,\"infantTotalTax\":0.0,\"infantFeePrice\":0.0,"
                        + "\"bundleCode\":\"A\",\"bundleName\":\"Plus\",\"origin\":\"CAI\",\"destination\":\"JED\","
                        + "\"includedServices\":[\"Bag\"],\"flightId\":\"J1\",\"expiresAt\":99,\"signature\":\"sig\"}"
                        + "}]}],\"returnJourney\":[]},\"currency\":\"EGP\"}"));
    }
}
