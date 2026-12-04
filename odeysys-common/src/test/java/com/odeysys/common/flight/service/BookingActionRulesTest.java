package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.AirlineRuleRepository;
import com.odeysys.common.flight.repository.AirlineRuleRepository.RuleRow;
import com.odeysys.common.flight.service.BookingActionRules.Action;
import com.odeysys.common.flight.service.BookingActionRules.Agent;
import com.odeysys.common.flight.service.BookingActionRules.Facts;
import com.odeysys.common.flight.service.BookingActionRules.LegCountries;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookingActionRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);
    private static final Agent AGENT = new Agent("AGN1", "BR1", "11", "22");
    private static final RuleRow ANY = new RuleRow("0", "0");

    private AirlineRuleRepository repository;
    private BookingActionRules rules;

    @BeforeEach
    void setUp() {
        repository = mock(AirlineRuleRepository.class);
        rules = new BookingActionRules(repository);
        when(repository.findSupplierId("AJet")).thenReturn(Optional.of(5));
        when(repository.hasRule(any(), any(), any())).thenReturn(true);
        when(repository.domesticInternational("2", "VF", "0")).thenReturn(List.of(new RuleRow("1", "1")));
        when(repository.branchRules(any(), any(), any(), any())).thenReturn(List.of(ANY));
        when(repository.agencyAndSupplierRules(any(), any(), any(), any(), any())).thenReturn(List.of());
    }

    private static Facts facts(TripType tripType, LocalDate departure, LegCountries... legs) {
        return new Facts(tripType, "VF", true, "AJet", List.of(legs), departure);
    }

    @Test
    void holdNeedsTheBranchRuleNoRestrictionAndADepartureOtherThanToday() {
        LegCountries international = new LegCountries(67, 191);
        assertThat(rules.allowed(Action.HOLD, facts(TripType.ONE_WAY, TODAY.plusDays(3), international), AGENT, TODAY))
                .isTrue();
        verify(repository).branchRules("0", "VF", "22", "0");
        verify(repository).agencyAndSupplierRules("11", "VF", "0", "0", "5");
        assertThat(rules.allowed(Action.HOLD, facts(TripType.ONE_WAY, TODAY, international), AGENT, TODAY)).isFalse();

        when(repository.agencyAndSupplierRules(any(), any(), any(), any(), any())).thenReturn(List.of(ANY));
        assertThat(rules.allowed(Action.HOLD, facts(TripType.ONE_WAY, TODAY.plusDays(3), international), AGENT, TODAY))
                .isFalse();
    }

    @Test
    void bookFollowsTheDomesticAndInternationalFlags() {
        LegCountries domestic = new LegCountries(67, 67);
        assertThat(rules.allowed(Action.BOOK, facts(TripType.ONE_WAY, TODAY, domestic), AGENT, TODAY)).isTrue();

        when(repository.domesticInternational("2", "VF", "0")).thenReturn(List.of(new RuleRow("0", "1")));
        assertThat(rules.allowed(Action.BOOK, facts(TripType.ONE_WAY, TODAY, domestic), AGENT, TODAY)).isFalse();

        when(repository.domesticInternational("2", "VF", "0")).thenReturn(List.of(new RuleRow("1", "1")));
        when(repository.agencyAndSupplierRules(any(), any(), any(), any(), any()))
                .thenReturn(List.of(new RuleRow("1", "0")));
        assertThat(rules.allowed(Action.BOOK, facts(TripType.ONE_WAY, TODAY, domestic), AGENT, TODAY)).isFalse();
        assertThat(rules.allowed(Action.BOOK, facts(TripType.ONE_WAY, TODAY, new LegCountries(67, 191)), AGENT,
                TODAY)).isTrue();
    }

    @Test
    void roundTripBookSkipsTheAirlineRuleCountAndErrorsAnswerFalse() {
        when(repository.hasRule(any(), any(), any())).thenReturn(false);
        LegCountries out = new LegCountries(67, 191);
        LegCountries back = new LegCountries(191, 67);
        assertThat(rules.allowed(Action.BOOK, facts(TripType.ROUND_TRIP, TODAY, out, back), AGENT, TODAY)).isTrue();
        assertThat(rules.allowed(Action.HOLD, facts(TripType.ROUND_TRIP, TODAY.plusDays(2), out, back), AGENT, TODAY))
                .isFalse();
        assertThat(rules.allowed(Action.BOOK, facts(TripType.ONE_WAY, TODAY, out), AGENT, TODAY)).isFalse();

        when(repository.hasRule(any(), any(), any())).thenReturn(true);
        when(repository.domesticInternational("2", "VF", "0")).thenReturn(List.of());
        assertThat(rules.allowed(Action.BOOK, facts(TripType.ONE_WAY, TODAY, out), AGENT, TODAY)).isFalse();

        when(repository.findSupplierId("AJet")).thenReturn(Optional.empty());
        assertThat(rules.allowed(Action.HOLD, facts(TripType.ONE_WAY, TODAY.plusDays(2), out), AGENT, TODAY)).isFalse();
    }

    @Test
    void withoutPlatingCarrierNothingIsAsked() {
        Facts facts = new Facts(TripType.ONE_WAY, null, true, "AJet", List.of(new LegCountries(67, 191)), TODAY);
        assertThat(rules.allowed(Action.BOOK, facts, AGENT, TODAY)).isFalse();
        verify(repository, never()).hasRule(any(), any(), any());
    }
}
