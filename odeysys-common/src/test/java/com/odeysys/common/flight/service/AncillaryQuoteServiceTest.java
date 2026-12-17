package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.client.AncillaryConnector.Ancillaries;
import com.odeysys.common.flight.client.AncillaryConnector.AncillaryPassenger;
import com.odeysys.common.flight.client.AncillaryConnector.Answer;
import com.odeysys.common.flight.client.AncillaryConnector.Bag;
import com.odeysys.common.flight.client.AncillaryConnector.MealOffer;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AncillaryQuoteServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(11, 12, "AGN1", 7,
            "EGP", "corr", "67", 1, 1);
    private static final SelectedExtras NO_EXTRAS = new SelectedExtras(List.of());
    private static final ConfirmedOfferFlags SELLS = new ConfirmedOfferFlags(false, false, false, null, false, null,
            false, true, false, false, false, false);

    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final AncillaryConnector connector = mock(AncillaryConnector.class);
    private final FlightTokenStore tokenStore = mock(FlightTokenStore.class);
    private final QuoteSigner signer = new QuoteSigner("secret", Duration.ofMinutes(20));
    private final AncillaryQuoteService service = new AncillaryQuoteService(mock(AddPaxService.class),
            new AncillaryCaller(accounts, List.of(connector)), tokenStore, signer);
    private final JsonMapper json = JsonMapper.builder().build();
    private final SelectedExtrasService extrasService = new SelectedExtrasService(signer, json);

    @BeforeEach
    void setUp() {
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(new SupplierAccount(5, "FlyNas", 0, 42, "c",
                "EGP", 0, 1, 1, Map.of())));
        when(connector.supports(any())).thenReturn(true);
        when(tokenStore.update(eq("TOK"), any(), eq("AGN1"), eq(7))).thenReturn(true);
    }

    private static PassengerInput adult(int sequence, String first) {
        return new PassengerInput(sequence, 1, 0, null, first, "Doe", null, null, null, null, null, "EG");
    }

    private static AncillaryPassenger sold(String ref, String first) {
        Bag bag = new Bag("S1", true, "CAI", "JED", "Bag 20", "B20", "20 KG", "20.06", 10.03, 3);
        MealOffer meal = new MealOffer("S1", "VGML", "Veg", "Vegetarian", "10.50", 5.25, 9, "CAI", "JED", "d", "a",
                "1", null, "100", "CAI/JED");
        return new AncillaryPassenger(ref, "ADT", first, null, "DOE", List.of(bag), List.of(), List.of(meal),
                List.of());
    }

    @Test
    void quotesEachPassengerByNameAndKeepsTheIdentityAndTheFareCheckFlag() {
        when(connector.ancillaries(any(), any(), any())).thenReturn(Answer.of(new Ancillaries("OFF-A", "resp-A", true,
                List.of(sold("T2", "JANE"), sold("T1", "JOHN")))));

        AncillaryQuoteService.Quote quote = service.quote(SEARCHER, "TOK", PaxTestFlights.oneWay("FlyNas", SELLS),
                List.of(adult(1, " John"), adult(2, "Jane"), adult(3, "Nobody")), NO_EXTRAS);

        assertThat(quote.offerId()).isEqualTo("OFF-A");
        assertThat(quote.passengers()).extracting(AncillaryQuoteService.PassengerQuote::passengerRefId)
                .containsExactly("T1", "T2", null);
        ServiceQuote.Data data = quote.passengers().getFirst().quote().flightServiceQuote();
        ServiceQuote.BaggageOption bag = data.baggage().onwardJourney().options().getFirst();
        assertThat(bag.baggagePrice()).isEqualTo(20.1);
        assertThat(bag.baggageMetaData().amount()).isEqualTo("20.06");
        ServiceQuote.Route route = data.ancillaries().onwardRoutes().getFirst();
        assertThat(route.route()).isEqualTo("CAI/JED");
        assertThat(route.meal().options().getFirst().mealPrice()).isEqualTo(10.5);
        assertThat(quote.passengers().getLast().quote().flightServiceQuote().baggage().onwardJourney().options())
                .isEmpty();

        ArgumentCaptor<ConfirmedFlight> stored = ArgumentCaptor.forClass(ConfirmedFlight.class);
        verify(tokenStore).update(eq("TOK"), stored.capture(), any(), eq(7));
        assertThat(stored.getValue().currentOfferId()).isEqualTo("OFF-A");
        assertThat(stored.getValue().fareCheckRequired()).isTrue();
    }

    @Test
    void theQuotedOptionsComeBackAsSelectedExtrasWithTheirPrices() {
        when(connector.ancillaries(any(), any(), any())).thenReturn(Answer.of(new Ancillaries("OFF-A", "resp-A", true,
                List.of(sold("T1", "JOHN")))));
        ConfirmedFlight flight = PaxTestFlights.oneWay("FlyNas", SELLS);
        ServiceQuote quote = service.quote(SEARCHER, "TOK", flight, List.of(adult(1, "John")), NO_EXTRAS).passengers()
                .getFirst().quote();

        String sent = json.writeValueAsString(quote);
        SelectedExtras extras = select(sent);
        assertThat(extras.total(flight.query())).isEqualByComparingTo("30.56");
        assertThat(extras.passengers().getFirst().meals()).hasSize(1);

        assertThatThrownBy(() -> select(sent.replace("\"20.06\"", "\"1.00\""))).isInstanceOfSatisfying(
                LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).isEqualTo(SelectedExtrasService.MSG_INVALID_REQUEST);
                });
    }

    private SelectedExtras select(String quoteJson) {
        return extrasService.select("TOK", "EGP", List.of(new SelectedExtrasService.PassengerQuote(1, true, "T1",
                json.readValue(quoteJson, Map.class))));
    }

    @Test
    void anOfferWithoutAncillariesIsNotSentToTheSupplier() {
        AncillaryQuoteService.Quote quote = service.quote(SEARCHER, "TOK",
                PaxTestFlights.oneWay("FlyNas", ConfirmedOfferFlags.NONE), List.of(adult(1, "John")), NO_EXTRAS);
        assertThat(quote.offerId()).isNull();
        assertThat(quote.passengers()).hasSize(1);
        verify(connector, never()).ancillaries(any(), any(), any());
    }
}
