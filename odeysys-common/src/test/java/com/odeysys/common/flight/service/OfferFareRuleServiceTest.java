package com.odeysys.common.flight.service;

import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.ChargeRuleRepository;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OfferFareRuleServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(11, 12, "AGN1", 7,
            "EGP", "corr", "67", 1, 2);
    private static final LocalDate DAY = LocalDate.of(2027, 1, 10);

    private final OfferStore offerStore = mock(OfferStore.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final PassengerStepRepository airports = mock(PassengerStepRepository.class);
    private final ChargeRuleRepository chargeRules = mock(ChargeRuleRepository.class);
    private final OfferFareRuleService service = new OfferFareRuleService(offerStore,
            new PaxFareRuleService(new NdcSupplierSettings()), accounts, airports, chargeRules);

    @BeforeEach
    void setUp() {
        ConfirmedFlight flight = PaxTestFlights.flight("AJet", TripType.ROUND_TRIP, DAY.atTime(8, 0),
                ConfirmedOfferFlags.NONE,
                List.of(" ############### rules and penalties for segment CAI -> JED ###############", "No refund"),
                1, 1, 0, "CAI", "JED", "JED", "CAI");
        when(offerStore.find("O1", "AGN1")).thenReturn(Optional.of(
                new OfferStore.StoredOffer("O1", "AGN1", 7, flight.query(), flight.offer())));
        when(offerStore.find("O1", "OTHER")).thenReturn(Optional.empty());
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(new SupplierAccount(5, "AJet", 0, 42, "c",
                "EGP", 0, 1, 1, Map.of())));
    }

    @Test
    void fullRulesComeFromTheStoredOffer() {
        assertThat(service.fullRules("AGN1", "O1")).get().satisfies(segments -> {
            assertThat(segments.getFirst().adultRules().getFirst().ruleDescription()).isEqualTo("No refund<br>");
            assertThat(segments.getFirst().childRules()).isNotNull();
            assertThat(segments.getFirst().infantRules()).isNull();
        });
    }

    @Test
    void anOfferOfAnotherAgencyIsNotFound() {
        assertThatThrownBy(() -> service.fullRules("OTHER", "O1"))
                .isInstanceOf(OfferFareRuleService.OfferNotFoundException.class);
    }

    @Test
    void chargeRulesUseTheFirstJourney() {
        when(airports.airportCountries(Set.of("CAI", "JED"))).thenReturn(Map.of("CAI", new AirportCountry(67, "EG"),
                "JED", new AirportCountry(194, "SA")));
        when(chargeRules.find(5, "XY", 67, 194, DAY, DAY))
                .thenReturn(List.of(new ChargeRuleRepository.ChargeRule("Change", "50 EGP")));

        assertThat(service.chargeRules(SEARCHER, "O1"))
                .containsExactly(new ChargeRuleRepository.ChargeRule("Change", "50 EGP"));
    }

    @Test
    void anAirportWithoutCountryHasNoChargeRules() {
        when(airports.airportCountries(any())).thenReturn(Map.of("CAI", new AirportCountry(67, "EG")));
        assertThat(service.chargeRules(SEARCHER, "O1")).isEmpty();
        verifyNoInteractions(chargeRules);
    }
}
