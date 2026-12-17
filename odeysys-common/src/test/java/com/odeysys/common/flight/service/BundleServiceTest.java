package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.client.AncillaryConnector.Answer;
import com.odeysys.common.flight.client.AncillaryConnector.Bundle;
import com.odeysys.common.flight.client.AncillaryConnector.BundlePrice;
import com.odeysys.common.flight.client.AncillaryConnector.Call;
import com.odeysys.common.flight.client.AncillaryConnector.JourneyBundles;
import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BundleServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(11, 12, "AGN1", 7,
            "EGP", "corr", "67", 1, 2);

    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final AncillaryConnector connector = mock(AncillaryConnector.class);
    private final QuoteSigner signer = new QuoteSigner("secret", Duration.ofMinutes(20));
    private final BundleService service = new BundleService(new NdcSupplierSettings(),
            new AncillaryCaller(accounts, List.of(connector)), signer);

    @BeforeEach
    void setUp() {
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(new SupplierAccount(5, "FlyNas", 0, 42, "c",
                "EGP", 0, 1, 1, Map.of())));
        when(connector.supports(any())).thenReturn(true);
    }

    private static ConfirmedFlight roundTrip(String supplier) {
        return PaxTestFlights.flight(supplier, TripType.ROUND_TRIP, LocalDateTime.of(2027, 1, 10, 8, 0),
                ConfirmedOfferFlags.NONE, null, 1, 1, 0, "CAI", "JED", "JED", "CAI");
    }

    private static JourneyBundles journey(String id, String origin, String destination, String... codes) {
        return new JourneyBundles(id, origin, destination, Stream.of(codes)
                .map(code -> new Bundle(code, "Name " + code, List.of("Bag"),
                        Map.of("ADT", new BundlePrice(100.5, 10, 1), "CHD", new BundlePrice(80, 8, 0)))).toList());
    }

    @Test
    void firstJourneyIsOnwardTheOtherReturnAndEachOptionIsSigned() {
        when(connector.bundles(any(), any())).thenReturn(Answer.of(List.of(journey("J1", "CAI", "JED", "A", "B"),
                journey("J2", "JED", "CAI", "C"))));

        ServiceQuote.Bundles bundles = service.bundles(SEARCHER, "TOK",
                roundTrip("FlyNas").withCurrentIdentity("OFF-P", "resp-P"));

        assertThat(bundles.onwardJourney()).singleElement().satisfies(d -> {
            assertThat(d.origin()).isEqualTo("CAI");
            assertThat(d.options()).extracting(ServiceQuote.BundleOption::bundleName)
                    .containsExactly("Name A", "Name B");
        });
        ServiceQuote.BundleMeta meta = bundles.returnJourney().getFirst().options().getFirst().bundleMetaData();
        assertThat(meta.flightId()).isEqualTo("J2");
        assertThat(meta.childTotalPrice()).isEqualTo(80);
        assertThat(meta.infantTotalPrice()).isZero();
        assertThat(QuoteSignatures.valid(signer, "TOK|EGP", meta)).isTrue();
        assertThat(QuoteSignatures.valid(signer, "TOK|USD", meta)).isFalse();

        ArgumentCaptor<Call> call = ArgumentCaptor.forClass(Call.class);
        verify(connector).bundles(any(), call.capture());
        assertThat(call.getValue().offerId()).isEqualTo("OFF-P");
        assertThat(call.getValue().responseId()).isEqualTo("resp-P");
    }

    @Test
    void aReturnWithoutOnwardBundlesStaysAReturn() {
        when(connector.bundles(any(), any())).thenReturn(Answer.of(List.of(journey("J1", "CAI", "JED"),
                journey("J2", "JED", "CAI", "C"))));
        ServiceQuote.Bundles bundles = service.bundles(SEARCHER, "TOK", roundTrip("FlyNas"));
        assertThat(bundles.onwardJourney()).isEmpty();
        assertThat(bundles.returnJourney()).hasSize(1);
    }

    @Test
    void suppliersWithoutBundlesAreNotCalled() {
        assertThat(service.bundles(SEARCHER, "TOK", roundTrip("AJet")))
                .isEqualTo(new ServiceQuote.Bundles(List.of(), List.of()));
        verify(connector, never()).bundles(any(), any());
    }

    @Test
    void aRefusalIsTheLegacyConflictAndNoAnswerABadRequestWithoutDetails() {
        when(connector.bundles(any(), any())).thenReturn(Answer.rejected("Offer expired"), Answer.failed("timeout"));
        assertThatThrownBy(() -> service.bundles(SEARCHER, "TOK", roundTrip("FlyNas")))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo("Offer expired");
                });
        assertThatThrownBy(() -> service.bundles(SEARCHER, "TOK", roundTrip("FlyNas")))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).isEqualTo(BundleService.MSG_FAILED);
                });
    }
}
