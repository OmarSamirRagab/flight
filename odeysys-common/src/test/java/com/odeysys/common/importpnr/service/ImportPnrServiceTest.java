package com.odeysys.common.importpnr.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.connector.ImportPnrConnector;
import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.flight.service.OfferPricer;
import com.odeysys.common.importpnr.ImportPnrTestData;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.repository.ImportPnrRepository;
import com.odeysys.common.importpnr.repository.ImportPnrRepository.BookedPnr;
import com.odeysys.common.importpnr.repository.ImportPnrSessionStore;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.odeysys.common.importpnr.ImportPnrTestData.SEARCHER;
import static com.odeysys.common.importpnr.ImportPnrTestData.john;
import static com.odeysys.common.importpnr.ImportPnrTestData.offer;
import static com.odeysys.common.importpnr.ImportPnrTestData.pnr;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImportPnrServiceTest {

    private static final SupplierAccount GALILEO = account("Galileo", 42);
    private static final SupplierAccount SABRE = account("Sabre", 55);

    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final ImportPnrConnector connector = mock(ImportPnrConnector.class);
    private final ImportPnrRepository repository = mock(ImportPnrRepository.class);
    private final BookingDetailsRepository organizations = mock(BookingDetailsRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final PassengerStepRepository airports = mock(PassengerStepRepository.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final OfferPricer pricer = mock(OfferPricer.class);
    private final ImportPnrSessionStore sessions = mock(ImportPnrSessionStore.class);
    private final ImportPnrService service = new ImportPnrService(accounts, List.of(connector),
            new ImportPnrChecks(repository, organizations, users, settings, airports), repository, rates, pricer,
            sessions);

    private static SupplierAccount account(String supplier, int credentialId) {
        return new SupplierAccount(1, supplier, 1, credentialId, "PCC" + credentialId, "USD", 0, 1, 1, Map.of());
    }

    @BeforeEach
    void setUp() {
        when(connector.supports(anyString())).thenAnswer(call -> "Galileo".equals(call.getArgument(0)));
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(SABRE, GALILEO));
        when(airports.airportCountries(any())).thenReturn(Map.of("CAI", new AirportCountry(67, "EG"), "DXB",
                new AirportCountry(5, "AE")));
        when(rates.rate("USD", "EGP", 42)).thenReturn(Optional.of(new BigDecimal("50")));
        when(repository.countryName("EG")).thenReturn(Optional.of("Egypt"));
        when(repository.restrictedAirline(any(), anyInt(), any())).thenReturn(Optional.empty());
        when(pricer.priceImported(any(), any(), any())).thenAnswer(call -> Optional.of(call.getArgument(0)));
        found(pnr(false, john()));
        price("10000");
    }

    private void found(ImportedPnr pnr) {
        when(connector.retrieve(GALILEO, "ABC123")).thenReturn(new Retrieval.Found(pnr));
    }

    private void price(String total) {
        when(connector.price(eq(GALILEO), any(), any())).thenReturn(new Pricing.Priced(offer(total), List.of("KEGY"),
                null, false, "{\"priced\":1}"));
    }

    private ImportPnrService.Imported search() {
        return service.search(SEARCHER, "BR1", " abc123 ", 42);
    }

    private static void refused(ThrowingCallable call, String message) {
        assertThatThrownBy(call).isInstanceOfSatisfying(LegacyApiException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(409);
            assertThat(e.getMessage()).isEqualTo(message);
        });
    }

    @Test
    void readsPricesAndKeepsThePnr() {
        ImportPnrService.Imported imported = search();

        ImportPnrSession session = imported.session();
        assertThat(session.rechecked()).isFalse();
        assertThat(session.pricingState()).isEqualTo("{\"priced\":1}");
        // A return trip is shown and booked as multi-city, but the pricing rules see the round trip.
        assertThat(session.flight().tripType()).isEqualTo(TripType.MULTI_CITY);
        assertThat(session.flight().query().adults()).isEqualTo(1);
        assertThat(session.flight().userId()).isEqualTo(7);
        verify(sessions).save(imported.token(), session);
        verify(connector).price(GALILEO, session.pnr(), new PriceRequest("EGP", new BigDecimal("50"), null));
        ArgumentCaptor<OfferPricer.ImportFacts> facts = ArgumentCaptor.forClass(OfferPricer.ImportFacts.class);
        verify(pricer).priceImported(any(), any(), facts.capture());
        assertThat(facts.getValue()).isEqualTo(new OfferPricer.ImportFacts("RoundTrip", "Egypt", List.of("KEGY"), null,
                false));
        verify(repository).saveHistory(eq("ABC123"), eq(11), eq(12), eq(7), eq(42), eq("66DQ"), any());
        JsonMapper json = JsonMapper.builder().build();
        assertThat(json.readValue(json.writeValueAsString(session), ImportPnrSession.class)).isEqualTo(session);
    }

    @Test
    void aPnrBookedHereIsNotImportedAgain() {
        for (BookedPnr booked : List.of(new BookedPnr(2, false, "AGN1", "BR1", 9),
                new BookedPnr(3, false, "AGN2", "BR1", 9),
                // An import that was ticketed, or whose ticketing has an unknown outcome.
                new BookedPnr(2, true, "AGN1", "BR1", 9), new BookedPnr(1, true, "AGN1", "BR1", 9))) {
            when(repository.bookings("ABC123")).thenReturn(List.of(booked));
            refused(this::search, ImportPnrChecks.MSG_ALREADY_EXISTS);
        }
        verify(connector, never()).retrieve(any(), any());
    }

    @Test
    void anEndedBookingOrAFailedImportOfTheSameAgencyMayBeImportedAgain() {
        when(repository.bookings("ABC123")).thenReturn(List.of(new BookedPnr(8, false, "AGN1", "BR1", 9),
                new BookedPnr(4, true, "agn1", "BR1", 9), new BookedPnr(0, true, "AGN1", "BR1", 9)));
        assertThat(search().token()).isNotBlank();
    }

    @Test
    void aPnrOfAnotherAgencyOrBranchIsNamed() {
        User agent = mock(User.class);
        when(agent.getFirstName()).thenReturn("Mona");
        when(users.findById(9)).thenReturn(Optional.of(agent));
        when(organizations.organizationName("AGN2")).thenReturn(Optional.of("Other Travel"));
        when(organizations.organizationName("BR2")).thenReturn(Optional.of("Branch Two"));
        when(repository.bookings("ABC123")).thenReturn(List.of(new BookedPnr(12, false, "AGN2", "BR1", 9)));
        refused(this::search, "One segment of this order is already booked by Other Travel (AGN2) and Mona , please "
                + "select the same details to book this segment.");
        when(repository.bookings("ABC123")).thenReturn(List.of(new BookedPnr(12, false, null, "BR2", 9)));
        refused(this::search, "One segment of this order is already booked by Branch Two (BR2) , please select the "
                + "same details to book this segment.");
        verify(connector, never()).retrieve(any(), any());
    }

    @Test
    void aPccOfAnotherAgencyOrASupplierWithoutConnectorIsRefused() {
        refused(() -> service.search(SEARCHER, "BR1", "ABC123", 99), "Organization does not support this pcc");
        refused(() -> service.search(SEARCHER, "BR1", "ABC123", 55), "Import PNR is not available for Sabre yet.");
        ImportPnrService bare = new ImportPnrService(accounts, List.of(), mock(ImportPnrChecks.class), repository,
                rates, pricer, sessions);
        refused(() -> bare.search(SEARCHER, "BR1", "ABC123", 42), "Import PNR is not available for Galileo yet.");
        verifyNoInteractions(sessions);
    }

    @Test
    void whatThePnrItselfMustHave() {
        when(connector.retrieve(GALILEO, "ABC123")).thenReturn(new Retrieval.Failed("RECORD LOCATOR NOT FOUND"));
        refused(this::search, "RECORD LOCATOR NOT FOUND");
        when(connector.retrieve(GALILEO, "ABC123")).thenReturn(new Retrieval.Failed(null));
        refused(this::search, ImportPnrService.MSG_ERROR);
        found(new ImportedPnr("ABC123", null, "66DQ", null, null, false, List.of(), List.of(), null));
        refused(this::search, "No Segments found for this PNR.");
        ImportedPnr.Passenger undocumented = new ImportedPnr.Passenger(PaxType.ADT, "MR", "A", "B", null, null, 0,
                true, null, null, null, null, null, null);
        found(pnr(false, undocumented));
        refused(this::search, "SSR is needed for the provided PNR: ABC123");
        ImportedPnr.Passenger child = new ImportedPnr.Passenger(PaxType.CHD, "", "A", "B", null, null, 8, false, null,
                null, null, "P1", LocalDate.now(), "EG");
        found(pnr(false, child));
        refused(this::search, ImportPnrService.MSG_NO_ADULT);
        verify(connector, never()).price(any(), any(), any());
        when(airports.airportCountries(any())).thenReturn(Map.of("CAI", new AirportCountry(67, "EG"), "DXB",
                new AirportCountry(67, "EG")));
        found(pnr(false, undocumented));
        assertThat(search().token()).isNotBlank();
    }

    @Test
    void theHoldPccFilterAllowsOnlyWhitelistedOffices() {
        when(settings.isActionEnabled("ENABLE_HOLD_PCC_VALIDATION")).thenReturn(true);
        refused(this::search, "The requested PNR cannot be imported. Please refer to Customer Service.");
        when(repository.isOfficeAllowed(42, "66DQ")).thenReturn(true);
        assertThat(search().token()).isNotBlank();
    }

    @Test
    void whatStopsThePricing() {
        when(repository.restrictedAirline("BR1", 11, "MS")).thenReturn(Optional.of("EgyptAir"));
        refused(this::search, "This airline(EgyptAir) is restricted to issue ticket. So kindly contact our support "
                + "team.");
        doReturn(Optional.empty()).when(pricer).priceImported(any(), any(), any());
        refused(this::search, ImportPnrService.MSG_ERROR);
        when(connector.price(any(), any(), any())).thenReturn(new Pricing.Failed("NO VALID FARE"));
        refused(this::search, "NO VALID FARE");
        when(rates.rate("USD", "EGP", 42)).thenReturn(Optional.empty());
        refused(this::search, "Not able to price due to conversion rate not found From (USD) To (EGP) for credential "
                + "- PCC42");
        verifyNoInteractions(sessions);
    }

    @Test
    void theRecheckReplacesThePriceUnderTheSameToken() {
        ImportPnrSession stored = search().session();
        when(sessions.find("TOK", "AGN1", 7)).thenReturn(Optional.of(stored));
        when(sessions.replace(eq("TOK"), any())).thenReturn(true);
        price("11000");

        ImportPnrService.Recheck recheck = service.recheck(SEARCHER, "TOK");

        assertThat(recheck.before()).isEqualByComparingTo("10000");
        assertThat(recheck.session().flight().offer().price().total()).isEqualByComparingTo("11000");
        assertThat(recheck.session().rechecked()).isTrue();
        assertThat(recheck.session().pnr()).isEqualTo(stored.pnr());
        verify(sessions).replace("TOK", recheck.session());
        // The fare shown before tells the connector which fare to look for.
        verify(connector).price(GALILEO, stored.pnr(), new PriceRequest("EGP", new BigDecimal("50"),
                new BigDecimal("10000")));
    }

    @Test
    void theRecheckRefusesAnUnknownTokenAnOfficeNoLongerAllowedAndAnExpiredOne() {
        ImportPnrSession stored = search().session();
        assertGone(() -> service.recheck(SEARCHER, "TOK"));
        when(sessions.find("TOK", "AGN1", 7)).thenReturn(Optional.of(stored));
        assertGone(() -> service.recheck(SEARCHER, "TOK"));
        when(settings.isActionEnabled("ENABLE_HOLD_PCC_VALIDATION")).thenReturn(true);
        refused(() -> service.recheck(SEARCHER, "TOK"), ImportPnrChecks.MSG_HOLD_PCC);
    }

    private static void assertGone(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(410));
    }

    @Test
    void aMissingHistoryRowDoesNotStopTheImport() {
        doThrow(new IllegalStateException("db")).when(repository).saveHistory(any(), anyInt(), anyInt(), anyInt(),
                anyInt(), any(), any());
        FlightOffer offer = search().session().flight().offer();
        assertThat(offer).isEqualTo(ImportPnrTestData.offer("10000"));
    }
}
