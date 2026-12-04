package com.odeysys.common.flight.service;

import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PassengerDetails;
import com.odeysys.common.flight.model.SupplierSettings;
import com.odeysys.common.flight.model.SupplierValidation;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PassengerDetailsServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 1, 10, 0);
    private static final Map<String, AirportCountry> COUNTRIES = Map.of(
            "CAI", new AirportCountry(67, "EG"), "HRG", new AirportCountry(67, "EG"),
            "JED", new AirportCountry(191, "SA"), "RUH", new AirportCountry(191, "SA"),
            "DXB", new AirportCountry(229, "AE"));

    private BookingActionRules rules;
    private PassengerStepRepository repository;
    private SystemSettingService systemSettings;
    private PassengerDetailsService service;

    @BeforeEach
    void setUp() {
        rules = mock(BookingActionRules.class);
        repository = mock(PassengerStepRepository.class);
        systemSettings = mock(SystemSettingService.class);
        when(repository.airportCountries(anySet())).thenReturn(COUNTRIES);
        when(rules.allowed(any(), any(), any(), any())).thenReturn(true);
        service = new PassengerDetailsService(new NdcSupplierSettings(), rules, repository, systemSettings,
                Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault()));
    }

    private static PassengerDetailsService.Agent agent(boolean payments) {
        return new PassengerDetailsService.Agent("AGN1", "BR1", "11", "22", 1, "a@b.c", "20-100", payments);
    }

    private static ConfirmedOfferFlags flags(boolean bundles, boolean ancRequired, boolean hasAnc, boolean seatRequired,
                                             boolean hasSeat) {
        return new ConfirmedOfferFlags(bundles, false, false, null, false, null, ancRequired, hasAnc, false, false,
                seatRequired, hasSeat);
    }

    private static ConfirmedFlight flight(String supplier, ConfirmedOfferFlags flags, String... airports) {
        return PaxTestFlights.flight(supplier, airports.length > 2 ? TripType.MULTI_CITY : TripType.ONE_WAY,
                LocalDateTime.of(2027, 1, 10, 8, 0), flags, null, 1, 0, 0, airports);
    }

    @Test
    void flagsOfAnAncillaryAndSeatSupplier() {
        PassengerDetails details = service.details(flight("AegeanKSA", flags(false, true, true, true, true), "CAI",
                "JED"), agent(true));

        assertThat(details.ndcIntegration()).isTrue();
        assertThat(details.addPaxAllowed()).isTrue();
        assertThat(details.ssrAllowed()).isTrue();
        assertThat(details.ssrRequired()).isTrue();
        assertThat(details.seatAllowed()).isTrue();
        assertThat(details.seatRequired()).isTrue();
        assertThat(details.bundleAllowed()).isFalse();
        assertThat(details.bookAndHoldAllowed()).isTrue();
        assertThat(details.directBookAllowed()).isTrue();
        assertThat(details.documentAllowed()).isTrue();
    }

    @Test
    void flagsFollowTheSupplierSettingsNotOnlyTheOffer() {
        // AegeanUAE has no seat map: an offer with seats still shows none. FlyNas has no hold; its bundle setting
        // turns bundles on without bundles in the offer.
        PassengerDetails aegeanUae = service.details(flight("AegeanUAE", flags(false, false, true, false, true),
                "CAI", "JED"), agent(true));
        assertThat(aegeanUae.seatAllowed()).isFalse();
        assertThat(aegeanUae.ssrAllowed()).isTrue();

        PassengerDetails flyNas = service.details(flight("FlyNas", flags(false, false, false, false, false),
                "CAI", "JED"), agent(true));
        assertThat(flyNas.bookAndHoldAllowed()).isFalse();
        assertThat(flyNas.bundleAllowed()).isTrue();
        assertThat(flyNas.bundleRequired()).isTrue();
        assertThat(flyNas.ssrAllowed()).isFalse();
        assertThat(flyNas.addPaxAllowed()).isTrue();

        PassengerDetails nesma = service.details(flight("Nesma", flags(true, false, true, false, true), "CAI",
                "JED"), agent(true));
        assertThat(nesma.addPaxAllowed()).isFalse();
        assertThat(nesma.ssrAllowed()).isFalse();
        assertThat(nesma.bundleAllowed()).isTrue();

        PassengerDetails unknown = service.details(flight("Galileo", flags(false, false, true, false, true), "CAI",
                "JED"), agent(true));
        assertThat(unknown.ndcIntegration()).isFalse();
        assertThat(unknown.addPaxAllowed()).isFalse();
        assertThat(unknown.bookAndHoldAllowed()).isFalse();
    }

    @Test
    void directBookNeedsTheAirlineRulesAndAPaymentMethod() {
        assertThat(service.details(flight("AJet", ConfirmedOfferFlags.NONE, "CAI", "JED"), agent(false))
                .directBookAllowed()).isFalse();
        when(rules.allowed(eq(BookingActionRules.Action.BOOK), any(), any(), any())).thenReturn(false);
        assertThat(service.details(flight("AJet", ConfirmedOfferFlags.NONE, "CAI", "JED"), agent(true))
                .directBookAllowed()).isFalse();
    }

    @Test
    void holdIsNotAskedWhenTheSupplierHasNoHold() {
        service.details(flight("FlyNas", ConfirmedOfferFlags.NONE, "CAI", "JED"), agent(true));
        verify(rules, never()).allowed(eq(BookingActionRules.Action.HOLD), any(), any(), any());
    }

    @Test
    void holdNeedsMoreThan24WholeHours() {
        LocalDateTime departure = LocalDateTime.of(2027, 1, 2, 12, 0);
        assertThat(PassengerDetailsService.moreThan1DayBeforeDeparture("XY", "AJet", departure,
                departure.minusHours(25))).isTrue();
        assertThat(PassengerDetailsService.moreThan1DayBeforeDeparture("XY", "AJet", departure,
                departure.minusHours(24).minusMinutes(59))).isFalse();
        assertThat(PassengerDetailsService.moreThan1DayBeforeDeparture("Egyptair", "Galileo", departure,
                departure.minusHours(30))).isFalse();
        assertThat(PassengerDetailsService.moreThan1DayBeforeDeparture("Nile Air", "sabre", departure,
                departure.minusHours(49))).isTrue();
        assertThat(PassengerDetailsService.moreThan1DayBeforeDeparture("Egyptair", "EgyptAirEgy", departure,
                departure.minusHours(30))).isTrue();

        ConfirmedFlight tomorrow = PaxTestFlights.flight("AJet", TripType.ONE_WAY, NOW.plusHours(20),
                ConfirmedOfferFlags.NONE, null, 1, 0, 0, "CAI", "JED");
        assertThat(service.details(tomorrow, agent(true)).bookAndHoldAllowed()).isFalse();
    }

    @Test
    void documentsForInternationalAndForDomesticOutsideEgypt() {
        assertThat(PassengerDetailsService.documentAllowed(query(TripType.ONE_WAY, "CAI", "JED"), COUNTRIES)).isTrue();
        assertThat(PassengerDetailsService.documentAllowed(query(TripType.ONE_WAY, "CAI", "HRG"), COUNTRIES)).isFalse();
        assertThat(PassengerDetailsService.documentAllowed(query(TripType.ONE_WAY, "JED", "RUH"), COUNTRIES)).isTrue();
        assertThat(PassengerDetailsService.documentAllowed(query(TripType.MULTI_CITY, "CAI", "HRG", "HRG", "DXB"),
                COUNTRIES)).isTrue();
        // Round trip: the first leg only.
        assertThat(PassengerDetailsService.documentAllowed(query(TripType.ROUND_TRIP, "CAI", "HRG", "HRG", "CAI"),
                COUNTRIES)).isFalse();
        // Unknown airports on both ends: no country, no documents (legacy null == null).
        assertThat(PassengerDetailsService.documentAllowed(query(TripType.ONE_WAY, "XXX", "YYY"), COUNTRIES)).isFalse();
    }

    @Test
    void iqamaForFlyNasOrIqamaSuppliersInsideSaudiArabia() {
        NdcSupplierSettings settings = new NdcSupplierSettings();
        assertThat(PassengerDetailsService.iqamaAllowed("FlyNasKSA", settings.of("FlyNasKSA"),
                query(TripType.ONE_WAY, "JED", "RUH"), COUNTRIES)).isTrue();
        assertThat(PassengerDetailsService.iqamaAllowed("FlyNas", settings.of("FlyNas"),
                query(TripType.ROUND_TRIP, "JED", "RUH", "RUH", "JED"), COUNTRIES)).isTrue();
        assertThat(PassengerDetailsService.iqamaAllowed("FlyNasUAE", settings.of("FlyNasUAE"),
                query(TripType.ONE_WAY, "JED", "RUH"), COUNTRIES)).isFalse();
        assertThat(PassengerDetailsService.iqamaAllowed("FlyNasKSA", settings.of("FlyNasKSA"),
                query(TripType.ONE_WAY, "JED", "CAI"), COUNTRIES)).isFalse();
        assertThat(PassengerDetailsService.iqamaAllowed("FlyNasKSA", settings.of("FlyNasKSA"),
                query(TripType.MULTI_CITY, "JED", "RUH", "RUH", "DXB"), COUNTRIES)).isFalse();
        assertThat(PassengerDetailsService.iqamaAllowed("AJet", SupplierSettings.NONE,
                query(TripType.ONE_WAY, "JED", "RUH"), COUNTRIES)).isFalse();
    }

    @Test
    void defaultContactFromTheSessionOrTheOrganization() {
        PassengerDetails fromSession = service.details(flight("AJet", ConfirmedOfferFlags.NONE, "CAI", "JED"),
                agent(true));
        assertThat(fromSession.defaultEmail()).isEqualTo("a@b.c");
        assertThat(fromSession.defaultPhone()).isEqualTo("100");
        assertThat(fromSession.defaultPhoneCode()).isEqualTo("20");

        when(repository.findOrganizationPhone("AGN1")).thenReturn(Optional.of("+20-2-12345"));
        PassengerDetails fromOrganization = service.details(flight("AJet", ConfirmedOfferFlags.NONE, "CAI", "JED"),
                new PassengerDetailsService.Agent("AGN1", "BR1", "11", "22", 0, "a@b.c", "20-100", true));
        assertThat(fromOrganization.defaultPhone()).isEqualTo("12345");
        assertThat(fromOrganization.defaultPhoneCode()).isEqualTo("+20-2");

        assertThat(PassengerDetailsService.splitPhone("0100")).containsExactly("0100", "");
        assertThat(PassengerDetailsService.splitPhone(null)).containsExactly(null, "");
    }

    @Test
    void supplierValidationHasTheLegacyJsonShape() {
        JsonMapper mapper = JsonMapper.builder().build();
        String defaults = mapper.writeValueAsString(SupplierValidations.of("AJet").adult());
        assertThat(defaults).startsWith("{\"passengerType\":[{\"validationName\":\"default\",\"validationData\":null}],"
                + "\"sequence\":");
        assertThat(defaults).endsWith(",\"combinations\":[{\"validationName\":\"fullNameValidation\",\"validationData\":"
                + "{\"fieldsNames\":[\"firstName\",\"lastName\"],\"validations\":[{\"validationName\":\"maxLength\","
                + "\"validationData\":50}]}}]}");

        SupplierValidation jazeera = SupplierValidations.of("JazeeraV4EGY");
        assertThat(mapper.writeValueAsString(jazeera.infant().dob())).isEqualTo("[{\"validationName\":\"default\","
                + "\"validationData\":null},{\"validationName\":\"ageLimit\",\"validationData\":{\"minimum\":14.0,"
                + "\"maximum\":730.0}}]");
        assertThat(SupplierValidations.of("JazeeraV4KSA")).isSameAs(SupplierValidations.DEFAULT_VALIDATION);

        SupplierValidation amadeus = SupplierValidations.of("AmadeusUAENDC");
        assertThat(mapper.writeValueAsString(amadeus.adult().combinations())).contains(
                "[\"firstName\",\"lastName\",\"dob\",\"title\"]", "\"validationData\":34");
        assertThat(mapper.writeValueAsString(amadeus.infant().combinations())).contains(
                "\"ADT.firstName\",\"ADT.lastName\",\"ADT.title\"]", "\"validationData\":54");
        assertThat(mapper.writeValueAsString(amadeus.child().combinations())).contains("\"validationData\":50");
    }

    private static FlightSearchQuery query(TripType tripType, String... airports) {
        List<FlightSearchQuery.Leg> legs = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < airports.length; i += 2) {
            legs.add(new FlightSearchQuery.Leg(airports[i], airports[i + 1], LocalDate.of(2027, 1, 10), "Economy",
                    List.of()));
        }
        return new FlightSearchQuery(tripType, legs, 1, 0, 0);
    }
}
