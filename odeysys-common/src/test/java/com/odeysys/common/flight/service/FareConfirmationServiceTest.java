package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.FareConfirmConnector;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FareConfirmationServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(10, 3, "AGN1", 5,
            "EGP", "c", "4", 1, 2);
    private static final FlightSearchQuery QUERY = new FlightSearchQuery(TripType.ONE_WAY, List.of(
            new FlightSearchQuery.Leg("CAI", "JED", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
    private static final SupplierAccount ACCOUNT = new SupplierAccount(7, "AJet", 0, 42, "cred", "USD", 0, 1, 1, Map.of());
    private static final FlightOffer.DiscountOffer SHOWN_OFFER = new FlightOffer.DiscountOffer(9, "img", "Summer");
    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

    private OfferStore offerStore;
    private SupplierAccountRepository accounts;
    private FareConfirmConnector connector;
    private OfferPricer pricer;
    private FlightTokenStore tokenStore;
    private FareConfirmationService service;

    private static FlightOffer priced(String supplierTotal, FlightOffer.DiscountOffer discountOffer) {
        FlightOffer offer = FlightUpsellServiceTest.offer(supplierTotal);
        return offer.withPricing(new FlightOffer.Pricing(Map.of(), BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO,
                new BigDecimal(supplierTotal).add(BigDecimal.TEN), BigDecimal.ZERO, discountOffer));
    }

    private static FlightOffer confirmedByConnector(String total) {
        FlightOffer offer = FlightUpsellServiceTest.offer(total);
        return new FlightOffer(offer.supplierName(), offer.supplierType(), offer.credentialId(), null, offer.journeys(),
                offer.paxFares(), offer.price(), null, null, false, true,
                new SupplierOfferState("ndc", "AJet", "EGY", "resp", "OFF-NEW", List.of("J")), null);
    }

    @BeforeEach
    void setUp() {
        offerStore = mock(OfferStore.class);
        accounts = mock(SupplierAccountRepository.class);
        connector = mock(FareConfirmConnector.class);
        pricer = mock(OfferPricer.class);
        tokenStore = mock(FlightTokenStore.class);
        when(accounts.findSearchAccounts(10, 3)).thenReturn(List.of(ACCOUNT));
        when(connector.supportsFareConfirm(ACCOUNT)).thenReturn(true);
        service = new FareConfirmationService(offerStore, accounts, List.of(connector), pricer, tokenStore,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void stored(FlightOffer offer, boolean upsell) {
        when(offerStore.find("x", "AGN1")).thenReturn(Optional.of(
                new OfferStore.StoredOffer("x", "AGN1", 5, QUERY, offer, upsell)));
    }

    @SuppressWarnings("unchecked")
    @Test
    void confirmsWithTheSupplierRepricesAndStoresUnderANewToken() {
        stored(priced("100", SHOWN_OFFER), false);
        when(connector.fareConfirm(any(), any(), any(), any())).thenReturn(new FareConfirmConnector.Confirmation(
                confirmedByConnector("120"), "fc-resp", "OFF-NEW", ConfirmedOfferFlags.NONE, null));
        // Pricing finds another discount offer now: the stored one is kept.
        when(pricer.price(any(), any())).thenAnswer(inv -> List.of(
                ((List<FlightOffer>) inv.getArgument(0)).getFirst().withPricing(priced("120", null).pricing())));

        FareConfirmationService.Outcome outcome = service.confirm(SEARCHER, "x", new BigDecimal("15"));

        ConfirmedFlight flight = outcome.flight();
        assertThat(outcome.token()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(flight.offer().price().total()).isEqualByComparingTo("120");
        assertThat(flight.offer().pricing().offer()).isEqualTo(SHOWN_OFFER);
        assertThat(flight.fareMismatch()).isTrue();
        assertThat(flight.fareConfirmResponseId()).isEqualTo("fc-resp");
        assertThat(flight.confirmedOfferId()).isEqualTo("OFF-NEW");
        assertThat(flight.bookingCycleId()).isEqualTo("resp");
        assertThat(flight.agentMarkup()).isEqualByComparingTo("15");
        assertThat(flight.userId()).isEqualTo(5);
        assertThat(flight.agencyCode()).isEqualTo("AGN1");
        assertThat(flight.tripType()).isEqualTo(TripType.ONE_WAY);
        assertThat(flight.createdAt()).isEqualTo(NOW);
        assertThat(flight.upsell()).isFalse();
        verify(tokenStore).save(outcome.token(), flight);
    }

    @Test
    void brandedFareIsNotSentToTheSupplierAgain() {
        FlightOffer offer = priced("100", SHOWN_OFFER);
        stored(offer, true);

        FareConfirmationService.Outcome outcome = service.confirm(SEARCHER, "x", new BigDecimal("-5"));

        assertThat(outcome.flight().offer()).isEqualTo(offer);
        assertThat(outcome.flight().fareMismatch()).isFalse();
        assertThat(outcome.flight().upsell()).isTrue();
        assertThat(outcome.flight().flags()).isEqualTo(ConfirmedOfferFlags.NONE);
        assertThat(outcome.flight().confirmedOfferId()).isEqualTo("OFF");
        assertThat(outcome.flight().agentMarkup()).isEqualByComparingTo("0");
        verify(connector, never()).fareConfirm(any(), any(), any(), any());
        verify(tokenStore).save(anyString(), any());
    }

    @Test
    void expiredOrForeignOfferIsNotAvailable() {
        when(offerStore.find("x", "AGN1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.confirm(SEARCHER, "x", null))
                .isInstanceOf(FareConfirmationService.OfferNotAvailableException.class);
    }

    @Test
    void credentialNoLongerSearchableIsNotAvailable() {
        stored(priced("100", null), false);
        when(accounts.findSearchAccounts(10, 3)).thenReturn(List.of());
        assertThatThrownBy(() -> service.confirm(SEARCHER, "x", null))
                .isInstanceOf(FareConfirmationService.OfferNotAvailableException.class);
        verify(connector, never()).fareConfirm(any(), any(), any(), any());
    }

    @Test
    void supplierErrorIsNotAvailableAndStoresNothing() {
        stored(priced("100", null), false);
        when(connector.fareConfirm(any(), any(), any(), any()))
                .thenReturn(FareConfirmConnector.Confirmation.failed("NDC 409 E1: expired"));
        assertThatThrownBy(() -> service.confirm(SEARCHER, "x", null))
                .isInstanceOf(FareConfirmationService.OfferNotAvailableException.class);
        verify(tokenStore, never()).save(anyString(), any());
    }

    @Test
    void offerDroppedByPricingIsNotAvailable() {
        stored(priced("100", null), false);
        when(connector.fareConfirm(any(), any(), any(), any())).thenReturn(new FareConfirmConnector.Confirmation(
                confirmedByConnector("100"), "fc", "OFF-NEW", ConfirmedOfferFlags.NONE, null));
        when(pricer.price(any(), any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.confirm(SEARCHER, "x", null))
                .isInstanceOf(FareConfirmationService.OfferNotAvailableException.class);
    }

    @Test
    void releaseDeletesOnlyThroughTheOwnerCheckOfTheStore() {
        service.release("tok", "AGN1", 5);
        verify(tokenStore).delete("tok", "AGN1", 5);
    }

    @Test
    void tokensAreRandom() {
        assertThat(FareConfirmationService.newToken()).isNotEqualTo(FareConfirmationService.newToken());
    }
}
