package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.client.AncillaryConnector.Answer;
import com.odeysys.common.flight.client.AncillaryConnector.SeatCell;
import com.odeysys.common.flight.client.AncillaryConnector.SeatDeck;
import com.odeysys.common.flight.client.AncillaryConnector.SeatMap;
import com.odeysys.common.flight.client.AncillaryConnector.SeatPassenger;
import com.odeysys.common.flight.client.AncillaryConnector.SeatRow;
import com.odeysys.common.flight.client.AncillaryConnector.SeatSegment;
import com.odeysys.common.flight.client.AncillaryConnector.SeatZone;
import com.odeysys.common.flight.dto.SeatMapResponse;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.SeatMapRuleRepository;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SeatMapServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(11, 12, "AGN1", 7,
            "EGP", "corr", "67", 1, 2);
    private static final SelectedExtras NO_EXTRAS = new SelectedExtras(List.of());

    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final AncillaryConnector connector = mock(AncillaryConnector.class);
    private final AddPaxService addPaxService = mock(AddPaxService.class);
    private final SeatMapRuleRepository rules = mock(SeatMapRuleRepository.class);
    private final FlightTokenStore tokenStore = mock(FlightTokenStore.class);
    private final QuoteSigner signer = new QuoteSigner("secret", Duration.ofMinutes(20));
    private final SeatMapService service = new SeatMapService(addPaxService,
            new AncillaryCaller(accounts, List.of(connector)), rules, tokenStore, signer);
    private final SelectedExtrasService extrasService = new SelectedExtrasService(signer,
            JsonMapper.builder().build());
    private final ConfirmedFlight flight = PaxTestFlights.oneWay("FlyNas", ConfirmedOfferFlags.NONE)
            .withCurrentIdentity("OFF-P", "resp-P");

    @BeforeEach
    void setUp() {
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(new SupplierAccount(5, "FlyNas", 0, 42, "c",
                "EGP", 0, 1, 1, Map.of())));
        when(connector.supports(any())).thenReturn(true);
        when(rules.find(5)).thenReturn(List.of("No exit row for children"));
        when(tokenStore.update(eq("TOK"), any(), eq("AGN1"), eq(7))).thenReturn(true);

        Map<String, SeatCell> seats = new HashMap<>();
        seats.put("A", new SeatCell("c1", "1A", "AvailablePaid", List.of("Window"), Map.of("T1", 134.33), null));
        seats.put("B", new SeatCell("c2", "1B", "AvailablePaid", List.of(), Map.of(), null));
        seats.put("C", new SeatCell("c3", "1C", "AvailablePaid", List.of(), Map.of("T1", 50.0), null));
        SeatZone zone = new SeatZone("Z1", "FIRST CLASS", Arrays.asList("A", null, "B", "C"),
                List.of(new SeatRow(1, seats)));
        when(connector.seatMap(any(), any())).thenReturn(Answer.of(new SeatMap(null, "resp-S",
                Map.of("T1", new SeatPassenger("A1", Map.of("SEG1", Set.of("1A", "1B")))),
                List.of(new SeatSegment("SEG1", "CAI", "JED", "d", null, null, null, "120", "XY", "100", null,
                        List.of(new SeatDeck("Lower", List.of(zone))))))));
    }

    private static PassengerInput passenger(int sequence, int type, String document) {
        return new PassengerInput(sequence, type, 0, null, "F" + sequence, "L", null, null, null, null,
                new PassengerInput.Document(1, document, LocalDate.of(2030, 1, 1)), "EG");
    }

    @Test
    void buildsTheCabinAndOffersOnlyWhatAPassengerMayTake() {
        SeatMapResponse response = service.seatMap(SEARCHER, "TOK", flight,
                List.of(passenger(1, 1, "A1"), passenger(2, 3, null)), NO_EXTRAS);

        assertThat(response.currency()).isEqualTo("EGP");
        assertThat(response.seatMapRules()).containsExactly("No exit row for children");
        assertThat(response.passengers()).containsExactly(
                new SeatMapResponse.Passenger("T1", 0, new SeatMapResponse.Name("F1", "L")),
                new SeatMapResponse.Passenger("-1", 2, new SeatMapResponse.Name("F2", "L")));
        SeatMapResponse.Segment segment = response.segments().getFirst();
        assertThat(segment.arrivalDateTime()).isEmpty();
        assertThat(segment.marketingCarrierCode()).isEqualTo("XY");
        assertThat(segment.cabinLayout().decks().getFirst().deck()).isEqualTo("MAIN");
        SeatMapResponse.Zone zone = segment.cabinLayout().decks().getFirst().zones().getFirst();
        assertThat(zone.cabinClass()).isEqualTo("FIRST_CLASS");
        assertThat(zone.columns().get(1)).isEqualTo(new SeatMapResponse.Column(1, "AISLE", "AISLE"));
        List<SeatMapResponse.Cell> cells = zone.rows().getFirst().cells();
        assertThat(cells).extracting(SeatMapResponse.Cell::cellCategory)
                .containsExactly("Seat", "Aisle", "Seat", "Seat");
        assertThat(cells.get(0).passengerSeatOffers()).singleElement().satisfies(offer -> {
            assertThat(offer.eligible()).isTrue();
            assertThat(offer.price()).isEqualTo(134.33);
        });
        // A paid seat without a price, and a priced seat the passenger may not take, are not offered.
        assertThat(cells.get(2).passengerSeatOffers().getFirst().eligible()).isFalse();
        assertThat(cells.get(3).passengerSeatOffers().getFirst().eligible()).isFalse();
        assertThat(cells.get(3).passengerSeatOffers().getFirst().price()).isZero();
    }

    @Test
    void keepsTheNewerSupplierIdentityAndCarriesOnWithoutOne() {
        service.seatMap(SEARCHER, "TOK", flight.withFareCheckRequired(true), List.of(passenger(1, 1, "A1")),
                NO_EXTRAS);
        ArgumentCaptor<ConfirmedFlight> stored = ArgumentCaptor.forClass(ConfirmedFlight.class);
        verify(tokenStore).update(eq("TOK"), stored.capture(), eq("AGN1"), eq(7));
        assertThat(stored.getValue().currentOfferId()).isEqualTo("OFF-P");
        assertThat(stored.getValue().currentResponseId()).isEqualTo("resp-S");
        assertThat(stored.getValue().fareCheckRequired()).isTrue();
    }

    @Test
    void aChosenSeatIsAcceptedBackOnlyUnchangedAndOnlyWhenEligible() {
        SeatMapResponse response = service.seatMap(SEARCHER, "TOK", flight, List.of(passenger(1, 1, "A1")), NO_EXTRAS);
        List<SeatMapResponse.Cell> cells = response.segments().getFirst().cabinLayout().decks().getFirst().zones()
                .getFirst().rows().getFirst().cells();

        SelectedExtras extras = select("TOK", cells.get(0), 134.33);
        assertThat(extras.total(flight.query())).isEqualByComparingTo("134.33");
        assertThat(extras.hasAncillaries()).isTrue();

        assertThatThrownBy(() -> select("TOK", cells.get(0), 1)).isInstanceOfSatisfying(
                LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> select("OTHER", cells.get(0), 134.33)).isInstanceOf(LegacyErrorModelException.class);
        assertThatThrownBy(() -> select("TOK", cells.get(3), 0)).isInstanceOf(LegacyErrorModelException.class);
    }

    private SelectedExtras select(String token, SeatMapResponse.Cell cell, double price) {
        SeatMapResponse.SeatOffer offer = cell.passengerSeatOffers().getFirst();
        Map<String, Object> seat = Map.of("cellId", cell.cellId(), "cellCode", cell.cellCode(), "price", price,
                "segmentCode", "SEG1", "signature", offer.signature(), "expiresAt", offer.expiresAt(), "zoneId", "Z1");
        return extrasService.select(token, "EGP", List.of(new SelectedExtrasService.PassengerQuote(1, true, "T1",
                Map.of("currency", "EGP", "flightServiceQuote", Map.of("onwardSelectedSeats", List.of(seat))))));
    }
}
