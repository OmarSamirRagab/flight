package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.flight.service.PassengerDetailsService;
import com.odeysys.common.flight.service.PaxFareRuleService;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.financial.service.FinancialService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PassengerDetailsPortalServiceTest {

    private final ConfirmedFlightLoader loader = mock(ConfirmedFlightLoader.class);

    private PassengerDetailsPortalService service(boolean enabled) {
        return new PassengerDetailsPortalService(loader, mock(PaxFareRuleService.class),
                mock(PassengerDetailsService.class), mock(FinancialService.class), mock(SearchResponseMapper.class),
                enabled, 0);
    }

    private static PortalSessionUser user(String agentId) {
        return PortalSessionUser.builder().userId(7).agencyCode("AGN1").agentId(agentId).agencyCurrency("EGP")
                .roundUpStatus(1).actualDecimalCount(2)
                .products(List.of(new PortalSessionUser.Product(SupplierAccountRepository.FLIGHT_PRODUCT_ID, "FL")))
                .build();
    }

    @Test
    void blankTokenIsTheLegacyBadRequestAndOffIsUnavailable() {
        assertThatThrownBy(() -> service(true).paxDetails(user("11"), " "))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).isEqualTo("One or more parameters are invalid or missing.");
                });
        assertThatThrownBy(() -> service(false).fareRules(user("11"), "TOK"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(503));
        verifyNoInteractions(loader);
    }

    @Test
    void totalAfterOnFlyMarkupLeavesTheMarkupsOutForAnAgent() {
        LocalDateTime dep = LocalDateTime.of(2027, 1, 10, 8, 0);
        FlightOffer.Segment segment = new FlightOffer.Segment("CAI", "JED", dep, dep.plusHours(2), null, null, 120,
                "XY", "1", "XY", "1", null, new FlightOffer.SegmentFare("Y", "K", null));
        FlightOffer offer = new FlightOffer("AJet", 0, 42, null, List.of(new FlightOffer.Journey("CAI", "JED", 0,
                "Economy", "XY", List.of(segment), new FlightOffer.JourneyFare(null, null, null, List.of()))),
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 1, BigDecimal.TEN, BigDecimal.ONE)),
                new FlightOffer.Price(BigDecimal.TEN, BigDecimal.ONE, new BigDecimal("11"), "EGP", BigDecimal.ONE,
                        "EGP", BigDecimal.ONE), null, null, false, true,
                new SupplierOfferState("ndc", "AJet", "EGY", "r", "o", List.of("J")),
                new FlightOffer.Pricing(Map.of(), BigDecimal.ONE, new BigDecimal("2"), BigDecimal.ZERO,
                        new BigDecimal("100.111"), new BigDecimal("7"), null));
        ConfirmedFlight flight = new ConfirmedFlight(7, "AGN1", TripType.ONE_WAY, false, "r", new BigDecimal("5"),
                new FlightSearchQuery(TripType.ONE_WAY, List.of(new FlightSearchQuery.Leg("CAI", "JED",
                        LocalDate.of(2027, 1, 10), "Economy", List.of())), 1, 0, 0),
                offer, "fc", "o", ConfirmedOfferFlags.NONE, false, Instant.now());

        // selling 100.111 - discount 2 (HALF_UP to 2 decimals)
        assertThat(PassengerDetailsPortalService.totalAfterOnFlyMarkup(flight, user("11")).amount())
                .isEqualByComparingTo("98.11");
        // + agency markup 7 + agent markup 5
        assertThat(PassengerDetailsPortalService.totalAfterOnFlyMarkup(flight, user(null)).amount())
                .isEqualByComparingTo("110.11");
    }
}
