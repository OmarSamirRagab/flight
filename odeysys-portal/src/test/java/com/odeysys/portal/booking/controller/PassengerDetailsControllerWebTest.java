package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierValidation;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareRule;
import com.odeysys.portal.booking.dto.FareRuleCheckResponse;
import com.odeysys.portal.booking.dto.PaxDetailsResponse;
import com.odeysys.portal.booking.dto.SegmentFareRule;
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

import java.math.BigDecimal;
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

@WebMvcTest(controllers = PassengerDetailsController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class PassengerDetailsControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PassengerDetailsPortalService service;

    @MockitoBean
    private com.odeysys.portal.booking.service.AddPaxPortalService addPaxService;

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
    void paxDetailsWritesLegacyOrderWithoutNullsAndEmptyStrings() throws Exception {
        SupplierValidation.PaxValidation none = new SupplierValidation.PaxValidation(List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        when(service.paxDetails(any(), eq("TOK"))).thenReturn(new PaxDetailsResponse(null, 2.5, 0.0,
                new Money(new BigDecimal("125"), "EGP"), true, false, false, true, true, true, true, false, false,
                false, true, true, true, false, true, "a@b.c", "100", "", null,
                new SupplierValidation(none, none, none), false, true));

        mvc.perform(get("/v2/booking/pax-details").session(session).header("FlightToken", "TOK"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"surchargepayment":2.5,"uccfTxnCharge":0.0,
                         "totalAmountAfterOnFlyMarkup":{"amount":125,"currency":"EGP"},"bookingSaveFlag":true,
                         "iqamaAllowed":false,"manualBooking":false,"changeEnable":true,"paxEmailEntryAllowed":true,
                         "documentAllowed":true,"ssrAllowed":true,"ssrRequired":false,"bundleAllowed":false,
                         "bundleRequired":false,"bookAndHoldAllowed":true,"directBookAllowed":true,"seatAllowed":true,
                         "seatRequired":false,"addPaxAllowed":true,"defaultEmail":"a@b.c","defaultPhone":"100",
                         "supplierValidation":{"adult":{"passengerType":[]}},"uccfTxn":false,"ndcIntegration":true}""",
                        false))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith(
                        "{\"surchargepayment\":2.5,\"uccfTxnCharge\":0.0,\"totalAmountAfterOnFlyMarkup\"")))
                .andExpect(content().string(org.hamcrest.Matchers.endsWith("\"uccfTxn\":false,\"ndcIntegration\":true}")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(
                        "defaultPhoneCode"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(
                        "flightToken"))));
    }

    @Test
    void fareRulesWriteNulls() throws Exception {
        FareRule rule = new FareRule(null, "No refund<br>", null);
        when(service.fareRules(any(), eq("TOK"))).thenReturn(new FareRuleCheckResponse(List.of(
                new SegmentFareRule(" CAI ", " JED ", List.of(rule), null, null))));

        mvc.perform(get("/v2/booking/fare-rule-check-pax").session(session).header("FlightToken", "TOK"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"segmentFareRuleMap\":[{\"origin\":\" CAI \",\"destination\":\" JED \","
                        + "\"adultFareRules\":[{\"heading\":null,\"ruleDescription\":\"No refund<br>\","
                        + "\"penalityList\":null}],\"childFareRules\":null,\"infantFareRules\":null}]}"));

        when(service.fareRules(any(), eq("NONE"))).thenReturn(new FareRuleCheckResponse(null));
        mvc.perform(get("/v2/booking/fare-rule-check-pax").session(session).header("FlightToken", "NONE"))
                .andExpect(content().string("{\"segmentFareRuleMap\":null}"));
    }

    @Test
    void goneAndBadTokenAnswerTheLegacyErrorModel() throws Exception {
        when(service.paxDetails(any(), eq("OLD"))).thenThrow(new LegacyErrorModelException(410,
                "Sorry, the selected flight is no longer available for booking."));
        mvc.perform(get("/v2/booking/pax-details").session(session).header("FlightToken", "OLD"))
                .andExpect(status().isGone())
                .andExpect(content().json("{\"errorCode\":410,\"typeCode\":null,\"message\":\"Sorry, the selected"
                        + " flight is no longer available for booking.\",\"technical\":null}", true));

        when(service.fareRules(any(), any())).thenThrow(new LegacyErrorModelException(400,
                "One or more parameters are invalid or missing."));
        mvc.perform(get("/v2/booking/fare-rule-check-pax").session(session))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"errorCode\":400,\"typeCode\":null,\"message\":\"One or more parameters"
                        + " are invalid or missing.\",\"technical\":null}", true));
    }
}
