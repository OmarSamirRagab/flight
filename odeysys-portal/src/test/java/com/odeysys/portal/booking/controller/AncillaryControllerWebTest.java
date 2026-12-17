package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.flight.dto.SeatMapResponse;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.flight.service.AncillaryQuoteService;
import com.odeysys.common.flight.service.BundleService;
import com.odeysys.common.flight.service.SeatMapService;
import com.odeysys.common.flight.service.SelectedExtrasService;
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
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
    private SeatMapService seatMapService;
    @MockitoBean
    private AncillaryQuoteService ancillaryQuoteService;
    @MockitoBean
    private SelectedExtrasService selectedExtrasService;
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
        ConfirmedFlight flight = mock(ConfirmedFlight.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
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

    @Test
    void seatMapHasTheLegacyShapeAndNeedsPassengers() throws Exception {
        ConfirmedFlight flight = mock(ConfirmedFlight.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
        when(passengerDetails.load(any(), eq("TOK"))).thenReturn(flight);
        SeatMapResponse.Zone zone = new SeatMapResponse.Zone("Z1", 1, 2, "ECONOMY",
                List.of(new SeatMapResponse.Column(0, "A", "SEAT")), List.of(new SeatMapResponse.Row(1, List.of(
                new SeatMapResponse.Cell("Seat", "c1", "1A", "A", "AvailablePaid", List.of("Window"),
                        List.of(new SeatMapResponse.SeatOffer("T1", true, 50, "sig", 99))),
                new SeatMapResponse.Cell("Aisle", null, null, null, null, null, List.of())))));
        when(seatMapService.seatMap(any(), eq("TOK"), eq(flight), argThat(p -> p.size() == 1), any())).thenReturn(
                new SeatMapResponse("EGP", List.of(new SeatMapResponse.Passenger("T1", 0,
                        new SeatMapResponse.Name("A", "B"))), List.of(new SeatMapResponse.Segment("SEG1", "CAI", "JED",
                        "d", "a", null, null, "120", "XY", "100", "XY", "100", "320", new SeatMapResponse.CabinLayout(
                        List.of(new SeatMapResponse.Deck("MAIN", List.of(zone)))))), "O", "R", List.of("Rule")));

        mvc.perform(post("/v2/booking/seat-map").session(session).header("FlightToken", "TOK")
                        .contentType("application/json").content("{\"passengers\":[{\"sequence\":1,\"passengerType\":1}],"
                                + "\"addPassengerDetailsOfferId\":\"X\",\"responseId\":\"Y\"}"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"currency\":\"EGP\",\"passengers\":[{\"passengerId\":\"T1\",\"type\":0,"
                        + "\"name\":{\"firstName\":\"A\",\"lastName\":\"B\"}}],\"segments\":[{\"segmentId\":\"SEG1\","
                        + "\"origin\":\"CAI\",\"destination\":\"JED\",\"departureDateTime\":\"d\","
                        + "\"arrivalDateTime\":\"a\",\"departureTerminal\":null,\"arrivalTerminal\":null,"
                        + "\"flightTime\":\"120\",\"operatingCarrierCode\":\"XY\",\"operatingFlightNumber\":\"100\","
                        + "\"marketingCarrierCode\":\"XY\",\"marketingFlightNumber\":\"100\",\"equipment\":\"320\","
                        + "\"cabinLayout\":{\"decks\":[{\"deck\":\"MAIN\",\"zones\":[{\"zoneId\":\"Z1\",\"rowCount\":1,"
                        + "\"columnCount\":2,\"cabinClass\":\"ECONOMY\",\"columns\":[{\"columnId\":0,\"label\":\"A\","
                        + "\"zoneType\":\"SEAT\"}],\"rows\":[{\"rowNumber\":1,\"cells\":[{\"cellCategory\":\"Seat\","
                        + "\"cellId\":\"c1\",\"cellCode\":\"1A\",\"column\":\"A\",\"cellAvailability\":\"AvailablePaid\","
                        + "\"cellCharacteristics\":[\"Window\"],\"passengerSeatOffers\":[{\"passengerId\":\"T1\","
                        + "\"eligible\":true,\"price\":50.0,\"signature\":\"sig\",\"expiresAt\":99}]},"
                        + "{\"cellCategory\":\"Aisle\",\"cellId\":null,\"cellCode\":null,\"column\":null,"
                        + "\"cellAvailability\":null,\"cellCharacteristics\":null,\"passengerSeatOffers\":[]}]}]}]}]}}],"
                        + "\"offerId\":\"O\",\"responseId\":\"R\",\"seatMapRules\":[\"Rule\"]}"));

        mvc.perform(post("/v2/booking/seat-map").session(session).header("FlightToken", "TOK")
                        .contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"message\":\"Passenger List Cannot Be Null\"}"));
    }

    @Test
    void ssrQuoteEchoesThePassengersWithoutInfants() throws Exception {
        ConfirmedFlight flight = mock(ConfirmedFlight.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
        when(passengerDetails.load(any(), eq("TOK"))).thenReturn(flight);
        ServiceQuote quote = new ServiceQuote(new ServiceQuote.Data(new ServiceQuote.Ancillaries(List.of(), List.of()),
                new ServiceQuote.Baggage(new ServiceQuote.BaggageDirection(List.of()),
                        new ServiceQuote.BaggageDirection(List.of())), null, null, null), "EGP");
        when(ancillaryQuoteService.quote(any(), eq("TOK"), eq(flight), argThat(p -> p.size() == 2), any()))
                .thenReturn(new AncillaryQuoteService.Quote("O", "R", List.of(
                        new AncillaryQuoteService.PassengerQuote("T1", quote),
                        new AncillaryQuoteService.PassengerQuote(null, quote))));
        long dob = java.time.LocalDate.of(1990, 5, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
                .toEpochMilli();

        mvc.perform(post("/v2/booking/ssr-quote").session(session).header("FlightToken", "TOK")
                        .contentType("application/json").content("""
                                {"passengers":[{"sequence":1,"passengerType":1,"title":0,"leadPassenger":true,
                                 "name":{"firstName":"A","lastName":"B"},"dob":"1990-05-01","email":"a@b",
                                 "phone":{"code":"20","number":"05123456789"},"nationality":"EG",
                                 "document":{"type":1,"id":"P1","expirationDate":""}},
                                 {"sequence":2,"passengerType":3,"assignedTo":1}]}"""))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"passengers\":[{\"sequence\":1,\"passengerType\":1,\"title\":0,"
                        + "\"assignedTo\":null,\"name\":{\"firstName\":\"A\",\"lastName\":\"B\"},"
                        + "\"leadPassenger\":true,\"dob\":" + dob + ",\"email\":\"a@b\",\"phone\":{\"number\":5123456789,"
                        + "\"code\":\"20\"},\"document\":{\"type\":1,\"id\":\"P1\",\"expirationDate\":null},"
                        + "\"nationality\":\"EG\",\"selectedPassengerId\":null,\"ticketNumber\":\"\","
                        + "\"frequentFlyer\":null,\"passengerRefID\":\"T1\",\"flightServiceQuote\":"
                        + "{\"flightServiceQuote\":{\"ancillaries\":{\"onwardRoutes\":[],\"returnRoutes\":[]},"
                        + "\"baggage\":{\"onwardJourney\":{\"options\":[]},\"returnJourney\":{\"options\":[]}},"
                        + "\"bundles\":null,\"onwardSelectedSeats\":null,\"returnSelectedSeats\":null},"
                        + "\"currency\":\"EGP\"}}],\"offerId\":\"O\",\"responseId\":\"R\"}"));
    }
}
