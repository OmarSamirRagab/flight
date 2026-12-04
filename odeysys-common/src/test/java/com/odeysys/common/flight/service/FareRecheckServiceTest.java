package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FareRecheckServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(3, 4, "AGN1", 7,
            "EGP", "corr", "67", 1, 2);
    private static final SupplierAccount ACCOUNT = new SupplierAccount(5, "AJet", 2, 42, "AJ", "EGP", 0, 1, 1,
            Map.of());

    private SupplierAccountRepository accounts;
    private OfferPricer pricer;
    private FlightTokenStore tokenStore;
    private FareRecheckService service;
    private ConfirmedFlight flight;

    @BeforeEach
    void setUp() {
        accounts = mock(SupplierAccountRepository.class);
        when(accounts.findSearchAccounts(3, 4)).thenReturn(List.of(ACCOUNT));
        pricer = mock(OfferPricer.class);
        tokenStore = mock(FlightTokenStore.class);
        when(tokenStore.update(eq("TOK"), any(), eq("AGN1"), eq(7))).thenReturn(true);
        service = new FareRecheckService(accounts, pricer, tokenStore,
                Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC));
        FlightOffer stored = PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE).offer();
        FlightOffer.Pricing p = stored.pricing();
        flight = PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE).withOffer(stored.withPricing(
                new FlightOffer.Pricing(p.perPax(), p.markup(), p.discount(), p.serviceCharge(), p.sellingPrice(),
                        p.agencyMarkup(), new FlightOffer.DiscountOffer(9, "img", "stored offer"))))
                .withCurrentIdentity("OFF-P", "resp-P");
    }

    private static FlightOffer repriced(FlightOffer offer, String sellingPrice) {
        FlightOffer.Pricing p = offer.pricing();
        return offer.withPricing(new FlightOffer.Pricing(p.perPax(), p.markup(), p.discount(), p.serviceCharge(),
                new BigDecimal(sellingPrice), p.agencyMarkup(), null));
    }

    @Test
    void pricesTheStoredOfferAgainAndStoresItKeepingDiscountOfferMarkupAndIds() {
        when(pricer.price(anyList(), any())).thenReturn(List.of(repriced(flight.offer(), "150")));

        FareRecheckService.Outcome outcome = service.recheck(SEARCHER, "TOK", flight, FareRecheckService.Mode.BOOK);

        assertThat(outcome.before()).isSameAs(flight);
        ConfirmedFlight after = outcome.after();
        assertThat(after.offer().pricing().sellingPrice()).isEqualByComparingTo("150");
        assertThat(after.offer().pricing().offer().description()).isEqualTo("stored offer");
        assertThat(after.agentMarkup()).isEqualByComparingTo("5");
        assertThat(after.confirmedOfferId()).isEqualTo("OFF-C");
        assertThat(after.currentResponseIdOrConfirmed()).isEqualTo("resp-P");
        verify(tokenStore).update("TOK", after, "AGN1", 7);
    }

    @Test
    void thePricerGetsTheStoredOfferAndTheAgentsContext() {
        when(pricer.price(anyList(), any())).thenReturn(List.of(flight.offer()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FlightOffer>> offers = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<OfferPricer.Context> context = ArgumentCaptor.forClass(OfferPricer.Context.class);

        service.recheck(SEARCHER, "TOK", flight, FareRecheckService.Mode.HOLD);

        verify(pricer).price(offers.capture(), context.capture());
        assertThat(offers.getValue()).containsExactly(flight.offer());
        assertThat(context.getValue().credentialNames()).isEqualTo(Map.of(42, "AJ"));
        assertThat(context.getValue().query()).isEqualTo(flight.query());
        assertThat(context.getValue().today()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(context.getValue().agencyGroupId()).isEqualTo(3);
    }

    @Test
    void anOfferDroppedByPricingIsAGoneFlightAndTheTokenIsCleared() {
        when(pricer.price(anyList(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.recheck(SEARCHER, "TOK", flight, FareRecheckService.Mode.BOOK))
                .isInstanceOfSatisfying(LegacyErrorModelException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(410));
        verify(tokenStore).delete("TOK", "AGN1", 7);
        verify(tokenStore, never()).update(any(), any(), any(), anyInt());
    }

    @Test
    void aCredentialNoLongerSearchableIsAGoneFlight() {
        when(accounts.findSearchAccounts(3, 4)).thenReturn(List.of());

        assertThatThrownBy(() -> service.recheck(SEARCHER, "TOK", flight, FareRecheckService.Mode.BOOK))
                .isInstanceOfSatisfying(LegacyErrorModelException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(410));
        verify(tokenStore).delete("TOK", "AGN1", 7);
    }

    @Test
    void aTokenThatExpiredMeanwhileIsGone() {
        when(pricer.price(anyList(), any())).thenReturn(List.of(flight.offer()));
        when(tokenStore.update(eq("TOK"), any(), eq("AGN1"), eq(7))).thenReturn(false);

        assertThatThrownBy(() -> service.recheck(SEARCHER, "TOK", flight, FareRecheckService.Mode.BOOK))
                .isInstanceOfSatisfying(LegacyErrorModelException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(410));
    }
}
