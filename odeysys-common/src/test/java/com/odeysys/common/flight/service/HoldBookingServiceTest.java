package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.HoldOutcome;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierSettings;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.settings.service.SystemSettingService;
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
import java.util.Optional;

import static com.odeysys.common.flight.service.HoldBookingRowsBuilderTest.AGENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HoldBookingServiceTest {

    private static final SupplierAccount ACCOUNT = new SupplierAccount(5, "AJet", 2, 42, "AJ", "EGP", 0, 1, 1,
            Map.of());
    private static final PassengerDetailsService.Agent RULE_AGENT = new PassengerDetailsService.Agent("AGN1", "BR1",
            "11", "12", 1, "agent@x.com", "100", false);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    private SupplierAccountRepository accounts;
    private HoldConnector connector;
    private HoldBookingWriter writer;
    private PassengerDetailsService passengerDetails;
    private NdcSupplierSettings supplierSettings;
    private SystemSettingService systemSettings;
    private FlightTokenStore tokenStore;
    private HoldBookingService service;
    private ConfirmedFlight flight;
    private HoldBookingWriter.SavedHold saved;

    @BeforeEach
    void setUp() {
        accounts = mock(SupplierAccountRepository.class);
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(ACCOUNT));
        connector = mock(HoldConnector.class);
        when(connector.supports(ACCOUNT)).thenReturn(true);
        writer = mock(HoldBookingWriter.class);
        passengerDetails = mock(PassengerDetailsService.class);
        PassengerStepRepository stepRepository = mock(PassengerStepRepository.class);
        when(stepRepository.airportCountries(any())).thenReturn(Map.of("CAI", new AirportCountry(1, "EG"),
                "JED", new AirportCountry(2, "SA")));
        BookingTravellerRepository travellers = mock(BookingTravellerRepository.class);
        when(travellers.findCountryId("EG")).thenReturn(Optional.of(67));
        ExchangeRateService exchangeRates = mock(ExchangeRateService.class);
        when(exchangeRates.rate(anyString(), anyString(), any())).thenReturn(Optional.of(new BigDecimal("0.02")));
        supplierSettings = mock(NdcSupplierSettings.class);
        when(supplierSettings.of(anyString())).thenReturn(SupplierSettings.NONE);
        systemSettings = mock(SystemSettingService.class);
        tokenStore = mock(FlightTokenStore.class);
        service = new HoldBookingService(accounts, List.of(connector), writer, passengerDetails, stepRepository,
                travellers, exchangeRates, supplierSettings, systemSettings, tokenStore,
                Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC));
        flight = PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE);
        saved = new HoldBookingWriter.SavedHold(100L, 200L, "AGN1BESMAIORD261204ABCDEF", "ODY-BR-F261204xyz123",
                new BigDecimal("132"), LocalDate.of(2027, 1, 10), 7);
        when(writer.saveNew(any(), eq(AGENT), eq(LocalDate.of(2027, 1, 10)), any())).thenReturn(saved);
        when(passengerDetails.bookAndHoldAllowed(flight, RULE_AGENT)).thenReturn(true);
    }

    private static List<PassengerInput> passengers() {
        return List.of(HoldBookingRowsBuilderTest.adult());
    }

    private HoldOutcome writtenOutcome() {
        ArgumentCaptor<HoldOutcome> outcome = ArgumentCaptor.forClass(HoldOutcome.class);
        verify(writer).applyOutcome(eq(saved), outcome.capture(), eq(42), eq("node1"), any());
        return outcome.getValue();
    }

    @Test
    void aHoldWithTheGdsPnrIsSavedOnHoldAndTheTokenIsDeleted() {
        when(connector.hold(eq(ACCOUNT), any())).thenReturn(HoldConnector.HoldResult.answered("ABC123", "GDS999",
                "btok"));

        HoldBookingService.Held held = service.hold("TOK", flight, passengers(), true, AGENT, RULE_AGENT, SelectedExtras.NONE);

        assertThat(held).isEqualTo(new HoldBookingService.Held(saved.orderId(), saved.bookingRef()));
        HoldOutcome outcome = writtenOutcome();
        assertThat(outcome.bookingStatus()).isEqualTo(HoldOutcome.ON_HOLD);
        assertThat(outcome.gdsPnr()).isEqualTo("GDS999");
        assertThat(outcome.bookingToken()).isEqualTo("btok");
        assertThat(outcome.lastTicketingDate()).isEqualTo(TODAY.plusDays(1));
        verify(tokenStore).delete("TOK", "AGN1", 7);
    }

    @Test
    void theSupplierGetsTheConfirmedOfferIdsThePassengersAndTheEmailChoice() {
        when(connector.hold(eq(ACCOUNT), any())).thenReturn(HoldConnector.HoldResult.answered(null, "G1", null));
        when(systemSettings.isActionEnabled(HoldBookingService.PAX_EMAIL_ENTRY_STATUS)).thenReturn(true);

        ConfirmedFlight afterAddPax = flight.withCurrentIdentity("OFF-P", "resp-P");
        when(passengerDetails.bookAndHoldAllowed(afterAddPax, RULE_AGENT)).thenReturn(true);

        service.hold("TOK", afterAddPax, passengers(), true, AGENT, RULE_AGENT, SelectedExtras.NONE);

        ArgumentCaptor<HoldConnector.HoldCall> call = ArgumentCaptor.forClass(HoldConnector.HoldCall.class);
        verify(connector).hold(eq(ACCOUNT), call.capture());
        assertThat(call.getValue().selectedOfferId()).isEqualTo("OFF-P");
        assertThat(call.getValue().fareConfirmResponseId()).isEqualTo("resp-P");
        assertThat(call.getValue().contactEmail()).isNull();
        assertThat(call.getValue().sendEmailNotification()).isTrue();
        assertThat(call.getValue().passengers()).isEqualTo(passengers());
    }

    @Test
    void withoutPassengerEmailEntryTheAgentsEmailIsTheContact() {
        when(connector.hold(eq(ACCOUNT), any())).thenReturn(HoldConnector.HoldResult.answered(null, "G1", null));

        service.hold("TOK", flight, passengers(), false, AGENT, RULE_AGENT, SelectedExtras.NONE);

        ArgumentCaptor<HoldConnector.HoldCall> call = ArgumentCaptor.forClass(HoldConnector.HoldCall.class);
        verify(connector).hold(eq(ACCOUNT), call.capture());
        assertThat(call.getValue().contactEmail()).isEqualTo("agent@x.com");
        assertThat(call.getValue().selectedOfferId()).isEqualTo("OFF-C");
        assertThat(call.getValue().fareConfirmResponseId()).isEqualTo("fc-resp");
    }

    @Test
    void aRejectedHoldIsWrittenFailedAndAnswers409WithTheOrder() {
        when(connector.hold(eq(ACCOUNT), any())).thenReturn(HoldConnector.HoldResult.of(HoldConnector.Kind.REJECTED,
                "NDC-1", "Fare not available"));

        assertThatThrownBy(() -> service.hold("TOK", flight, passengers(), false, AGENT, RULE_AGENT, SelectedExtras.NONE))
                .isInstanceOfSatisfying(BookingFailedException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo(HoldBookingService.MSG_BOOKING_FAILED);
                    assertThat(e.getData()).isEqualTo(new BookingFailedException.Data(saved.orderId(),
                            saved.bookingRef()));
                });
        HoldOutcome outcome = writtenOutcome();
        assertThat(outcome.bookingStatus()).isEqualTo(HoldOutcome.BOOKING_FAILED);
        assertThat(outcome.errorCode()).isEqualTo("NDC-1");
        assertThat(outcome.errorMessage()).isEqualTo("Fare not available");
        verify(tokenStore).delete("TOK", "AGN1", 7);
    }

    @Test
    void theUnderProcessSettingChangesTheFailureMessage() {
        when(connector.hold(eq(ACCOUNT), any())).thenReturn(HoldConnector.HoldResult.of(HoldConnector.Kind.UNCERTAIN,
                "TIMEOUT", "read timed out"));
        when(systemSettings.isActionEnabled(HoldBookingService.SHOW_BOOKING_UNDER_PROCESS)).thenReturn(true);

        assertThatThrownBy(() -> service.hold("TOK", flight, passengers(), false, AGENT, RULE_AGENT, SelectedExtras.NONE))
                .isInstanceOf(BookingFailedException.class)
                .hasMessage(HoldBookingService.MSG_BOOKING_UNDER_PROCESS);
        assertThat(writtenOutcome().needsReview()).isTrue();
    }

    @Test
    void aSupplierCallThatThrowsIsAFailedBookingNotA500() {
        when(connector.hold(eq(ACCOUNT), any())).thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> service.hold("TOK", flight, passengers(), false, AGENT, RULE_AGENT, SelectedExtras.NONE))
                .isInstanceOf(BookingFailedException.class);
        assertThat(writtenOutcome().bookingStatus()).isEqualTo(HoldOutcome.BOOKING_FAILED);
    }

    @Test
    void whenTheOutcomeCannotBeWrittenTheStatusIsStillRecorded() {
        when(connector.hold(eq(ACCOUNT), any())).thenReturn(HoldConnector.HoldResult.answered("P", "G", "t"));
        doThrow(new IllegalStateException("db")).when(writer).applyOutcome(any(), any(), anyInt(), any(), any());

        HoldBookingService.Held held = service.hold("TOK", flight, passengers(), false, AGENT, RULE_AGENT, SelectedExtras.NONE);

        assertThat(held.bookingRef()).isEqualTo(saved.bookingRef());
        verify(writer).markStatusOnly(eq(saved), eq(HoldOutcome.ON_HOLD), eq("ERR"), anyString(), any());
    }

    @Test
    void aHoldThePassengerPageWouldNotOfferIsRefusedBeforeAnythingIsSaved() {
        when(passengerDetails.bookAndHoldAllowed(flight, RULE_AGENT)).thenReturn(false);

        assertThatThrownBy(() -> service.hold("TOK", flight, passengers(), false, AGENT, RULE_AGENT, SelectedExtras.NONE))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
        verify(writer, never()).saveNew(any(), any(), any(), any());
        verify(connector, never()).hold(any(), any());
    }

    @Test
    void invalidPassengersAreRefusedBeforeAnythingIsSaved() {
        PassengerInput noName = new PassengerInput(1, 1, 0, null, "", "", LocalDate.of(1990, 1, 1), "o@x.com", "20",
                "100", new PassengerInput.Document(1, "a1234567", LocalDate.of(2030, 1, 1)), "EG");

        assertThatThrownBy(() -> service.hold("TOK", flight, List.of(noName), false, AGENT, RULE_AGENT, SelectedExtras.NONE))
                .isInstanceOf(LegacyErrorModelException.class);
        verify(writer, never()).saveNew(any(), any(), any(), any());
    }

    @Test
    void anAccountNoLongerSearchableMeansTheFlightIsGone() {
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of());

        assertThatThrownBy(() -> service.hold("TOK", flight, passengers(), false, AGENT, RULE_AGENT, SelectedExtras.NONE))
                .isInstanceOf(LegacyErrorModelException.class)
                .satisfies(e -> assertThat(((LegacyErrorModelException) e).getStatus()).isEqualTo(410));
        verify(writer, never()).saveNew(any(), any(), any(), any());
    }

    @Test
    void anAnswerIsAHoldWithTheGdsPnrOrWithTheAirlinePnrOfAnAllowedVendor() {
        HoldConnector.HoldResult airlineOnly = HoldConnector.HoldResult.answered("ABC", null, "t");
        assertThat(service.outcome(airlineOnly, "AJet", TODAY).onHold()).isFalse();
        assertThat(service.outcome(airlineOnly, "FlyDubai", TODAY).onHold()).isTrue();
        when(supplierSettings.of("AJet")).thenReturn(new SupplierSettings(true, false, false, false, false, false));
        assertThat(service.outcome(airlineOnly, "AJet", TODAY).onHold()).isTrue();

        HoldOutcome none = service.outcome(HoldConnector.HoldResult.answered(null, null, null), "FlyDubai", TODAY);
        assertThat(none.bookingStatus()).isEqualTo(HoldOutcome.BOOKING_FAILED);
        assertThat(none.answered()).isTrue();
    }

    @Test
    void randomSuffixIsTheDateAndSixLettersOrDigits() {
        assertThat(HoldBookingService.randomSuffix(TODAY)).matches("261204[A-Za-z0-9]{6}");
    }

    @Test
    void theHoldIsSavedAndSentWithTheExtrasOrNotMade() {
        SelectedExtras extras = new SelectedExtras(List.of(ExtraRowsBuilderTest.passenger("T1", PaxType.ADT, true,
                List.of(), List.of(ExtraRowsBuilderTest.bag("B20", "20.50", 2, true, "S1", "CAI", "JED")),
                List.of())));
        assertThatThrownBy(() -> service.hold("TOK", flight, passengers(), true, AGENT, RULE_AGENT, extras))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getMessage())
                        .isEqualTo(HoldBookingService.MSG_EXTRAS_NOT_SUPPORTED));
        verify(writer, never()).saveNew(any(), any(), any(), any());

        when(connector.supportsExtras(any(), any())).thenReturn(true);
        try {
            service.hold("TOK", flight, passengers(), true, AGENT, RULE_AGENT, extras);
        } catch (RuntimeException outcomeNotTested) {
            // Only what is saved and sent matters here.
        }
        ArgumentCaptor<HoldBookingRows> rows = ArgumentCaptor.forClass(HoldBookingRows.class);
        verify(writer).saveNew(rows.capture(), any(), any(), any());
        assertThat(rows.getValue().extrasTotal()).isEqualByComparingTo("20.50");
        ArgumentCaptor<HoldConnector.HoldCall> call = ArgumentCaptor.forClass(HoldConnector.HoldCall.class);
        verify(connector).hold(any(), call.capture());
        assertThat(call.getValue().extras()).isEqualTo(extras);
    }
}
