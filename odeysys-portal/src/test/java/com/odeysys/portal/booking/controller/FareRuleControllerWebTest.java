package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SegmentFareRules;
import com.odeysys.common.flight.repository.ChargeRuleRepository;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.flight.service.OfferFareRuleService;
import com.odeysys.common.flight.service.PaxFareRuleService;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.service.FareRulePortalService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = FareRuleController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.flight.search.enabled=true"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class,
        FareRulePortalService.class})
class FareRuleControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);
    private static final String BODY = "{\"tripType\":\"OneWay\",\"offers\":{\"O1\":{\"journeyReferenceIds\":[\"J\"]}},"
            + "\"journeys\":{}}";
    private static final String RULES_JSON = "{\"segmentFareRuleMap\":[{\"origin\":\" CAI \",\"destination\":\" JED \","
            + "\"adultFareRules\":[{\"heading\":null,\"ruleDescription\":\"R<br>\",\"penalityList\":null}],"
            + "\"childFareRules\":null,\"infantFareRules\":null}]}";
    private static final Optional<List<SegmentFareRules>> RULES = Optional.of(List.of(new SegmentFareRules(" CAI ",
            " JED ", List.of(new SegmentFareRules.Rule(null, "R<br>", null)), null, null)));

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PassengerDetailsPortalService passengerDetails;
    @MockitoBean
    private PaxFareRuleService paxFareRules;
    @MockitoBean
    private OfferFareRuleService offerFareRules;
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
                .agentId("11").branchId("12").products(List.of(new PortalSessionUser.Product(
                        SupplierAccountRepository.FLIGHT_PRODUCT_ID, "FL"))).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void fareRuleCheckReadsTheTokenHeader() throws Exception {
        ConfirmedFlight flight = mock(ConfirmedFlight.class);
        FlightOffer offer = mock(FlightOffer.class);
        when(flight.offer()).thenReturn(offer);
        when(offer.supplierName()).thenReturn("AJet");
        when(passengerDetails.load(any(), eq("TOK"))).thenReturn(flight);
        when(paxFareRules.fullFareRulesAllowed("AJet")).thenReturn(true);
        when(paxFareRules.fareRules(flight)).thenReturn(RULES);

        mvc.perform(get("/v2/booking/fare-rule-check").session(session).header("token", "TOK"))
                .andExpect(status().isOk()).andExpect(content().string(RULES_JSON));

        when(paxFareRules.fullFareRulesAllowed("AJet")).thenReturn(false);
        mvc.perform(get("/v2/booking/fare-rule-check").session(session).header("token", "TOK"))
                .andExpect(status().isConflict())
                .andExpect(content().json("{\"message\":\"Supplier Does not Support Full Fare Rule\"}"));
    }

    @Test
    void searchAndLccRulesReadOnlyTheOfferId() throws Exception {
        when(offerFareRules.fullRules("AGN1", "O1")).thenReturn(RULES);
        mvc.perform(post("/v2/booking/fare-rule-check-search").session(session).contentType("application/json")
                        .content(BODY))
                .andExpect(status().isOk()).andExpect(content().string(RULES_JSON));

        when(offerFareRules.chargeRules(any(), eq("O1")))
                .thenReturn(List.of(new ChargeRuleRepository.ChargeRule("Change", null)));
        mvc.perform(post("/v2/booking/LCC-fare-rule").session(session).contentType("application/json").content(BODY))
                .andExpect(status().isOk())
                .andExpect(content().string("[{\"name\":\"Change\",\"description\":null}]"));
    }

    @Test
    void anExpiredOrMissingOfferIsTheLegacyErrorModel() throws Exception {
        String gone = "{\"errorCode\":409,\"typeCode\":\"FC-001\",\"message\":\"Sorry, the selected flight is no longer"
                + " available for booking.\",\"technical\":null}";
        when(offerFareRules.chargeRules(any(), eq("O1")))
                .thenThrow(new OfferFareRuleService.OfferNotFoundException("O1"));
        mvc.perform(post("/v2/booking/LCC-fare-rule").session(session).contentType("application/json").content(BODY))
                .andExpect(status().isConflict()).andExpect(content().json(gone, true));
        mvc.perform(post("/v2/booking/fare-rule-check-search").session(session).contentType("application/json")
                        .content("{}"))
                .andExpect(status().isConflict()).andExpect(content().json(gone, true));
    }
}
