package com.odeysys.common.flight.service;

import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.ValidationException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.PassengerConnector;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AddPaxServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(3, 4, "AGN1", 7,
            "EGP", "corr", "67", 1, 2);
    private static final SupplierAccount ACCOUNT = new SupplierAccount(5, "AJet", 2, 42, "AJ", "EGP", 0, 1, 1,
            Map.of());
    private static final PassengerInput WITH_DOCUMENT = new PassengerInput(1, 1, 0, null, "A", "B",
            LocalDate.of(1990, 1, 1), "a@b", "20", "1", new PassengerInput.Document(1, "P1", LocalDate.of(2030, 1, 1)),
            "EG");

    private PassengerConnector connector;
    private PassengerStepRepository repository;
    private FlightTokenStore tokenStore;
    private AddPaxService service;

    @BeforeEach
    void setUp() {
        SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
        when(accounts.findSearchAccounts(3, 4)).thenReturn(List.of(ACCOUNT));
        connector = mock(PassengerConnector.class);
        when(connector.supportsAddPax(ACCOUNT)).thenReturn(true);
        repository = mock(PassengerStepRepository.class);
        when(repository.airportCountries(anySet())).thenReturn(Map.of("CAI", new AirportCountry(67, "EG"),
                "HRG", new AirportCountry(67, "EG"), "JED", new AirportCountry(191, "SA")));
        tokenStore = mock(FlightTokenStore.class);
        when(tokenStore.update(eq("TOK"), any(), eq("AGN1"), eq(7))).thenReturn(true);
        service = new AddPaxService(accounts, List.of(connector), repository, tokenStore);
    }

    @Test
    void internationalTripsNeedEveryDocumentFieldOfEveryPassenger() {
        PassengerInput noDocument = new PassengerInput(1, 1, 0, null, "A", "B", null, null, null, null, null, "EG");
        PassengerInput partial = new PassengerInput(2, 1, 0, null, "C", "D", null, null, null, null,
                new PassengerInput.Document(1, " ", null), "EG");
        ConfirmedFlight flight = PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE);

        assertThatThrownBy(() -> service.addPassengers(SEARCHER, "TOK", flight, List.of(noDocument, partial)))
                .isInstanceOfSatisfying(ValidationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(422);
                    assertThat(e.getMessage()).isEqualTo(
                            "Travel document details are required for all passengers on international flights");
                    assertThat(e.getDetails()).extracting(ErrorDetail::field).containsExactly(
                            "passengers[0].document.type", "passengers[0].document.id",
                            "passengers[0].document.expirationDate", "passengers[1].document.id",
                            "passengers[1].document.expirationDate");
                    assertThat(e.getDetails().getFirst().code()).isEqualTo("DOCUMENT_TYPE_REQUIRED");
                });
        verify(connector, never()).addPassengers(any(), any(), any(), any(), any(), any());
    }

    @Test
    void domesticEgyptNeedsNoDocumentsAndTheNewIdentityIsKept() {
        ConfirmedFlight flight = PaxTestFlights.flight("AJet", com.odeysys.common.flight.model.TripType.ONE_WAY,
                java.time.LocalDateTime.of(2027, 1, 10, 8, 0), ConfirmedOfferFlags.NONE, null, 1, 0, 0, "CAI", "HRG");
        PassengerInput noDocument = new PassengerInput(1, 1, 0, null, "A", "B", null, null, null, null, null, "EG");
        when(connector.addPassengers(eq(ACCOUNT), any(), eq("fc-resp"), eq("OFF-C"), any(), eq("corr")))
                .thenReturn(new PassengerConnector.AddPaxResult("OFF-P", "resp-P", null, null));

        AddPaxService.Outcome outcome = service.addPassengers(SEARCHER, "TOK", flight, List.of(noDocument));

        assertThat(outcome).isEqualTo(new AddPaxService.Outcome("OFF-P", "resp-P"));
        ArgumentCaptor<ConfirmedFlight> stored = ArgumentCaptor.forClass(ConfirmedFlight.class);
        verify(tokenStore).update(eq("TOK"), stored.capture(), eq("AGN1"), eq(7));
        assertThat(stored.getValue().currentOfferId()).isEqualTo("OFF-P");
        assertThat(stored.getValue().currentResponseId()).isEqualTo("resp-P");
        assertThat(stored.getValue().confirmedOfferId()).isEqualTo("OFF-C");

        // A second add-pax continues from the latest response id, still with the confirmed offer id.
        when(connector.addPassengers(eq(ACCOUNT), any(), eq("resp-P"), eq("OFF-C"), any(), eq("corr")))
                .thenReturn(new PassengerConnector.AddPaxResult("OFF-Q", "resp-Q", null, null));
        assertThat(service.addPassengers(SEARCHER, "TOK", stored.getValue(), List.of(noDocument)).responseId())
                .isEqualTo("resp-Q");
    }

    @Test
    void supplierRefusalIsTheLegacyBadRequestAndOtherFailuresConflict() {
        ConfirmedFlight flight = PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE);
        when(connector.addPassengers(any(), any(), any(), any(), any(), any()))
                .thenReturn(PassengerConnector.AddPaxResult.rejected("Invalid passenger"));
        assertThatThrownBy(() -> service.addPassengers(SEARCHER, "TOK", flight, List.of(WITH_DOCUMENT)))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).isEqualTo("Invalid passenger");
                    assertThat(e.hasRequestId()).isTrue();
                });

        when(connector.addPassengers(any(), any(), any(), any(), any(), any()))
                .thenReturn(PassengerConnector.AddPaxResult.failed("timeout"));
        assertThatThrownBy(() -> service.addPassengers(SEARCHER, "TOK", flight, List.of(WITH_DOCUMENT)))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
        verify(tokenStore, never()).update(any(), any(), any(), any(Integer.class));
    }

    @Test
    void unsupportedSupplierConflictsAndAnExpiredTokenIsGone() {
        ConfirmedFlight flight = PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE);
        when(connector.supportsAddPax(ACCOUNT)).thenReturn(false);
        assertThatThrownBy(() -> service.addPassengers(SEARCHER, "TOK", flight, List.of(WITH_DOCUMENT)))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo(AddPaxService.MSG_NOT_SUPPORTED);
                });

        when(connector.supportsAddPax(ACCOUNT)).thenReturn(true);
        when(connector.addPassengers(any(), any(), any(), any(), any(), any()))
                .thenReturn(new PassengerConnector.AddPaxResult("OFF-P", "resp-P", null, null));
        when(tokenStore.update(eq("TOK"), any(), eq("AGN1"), eq(7))).thenReturn(false);
        assertThatThrownBy(() -> service.addPassengers(SEARCHER, "TOK", flight, List.of(WITH_DOCUMENT)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(410));
    }
}
