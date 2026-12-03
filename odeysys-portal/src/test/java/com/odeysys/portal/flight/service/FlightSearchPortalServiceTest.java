package com.odeysys.portal.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.dto.Airport;
import com.odeysys.portal.flight.dto.Route;
import com.odeysys.portal.flight.dto.SearchRequest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlightSearchPortalServiceTest {

    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final String IN_10 = LocalDate.now().plusDays(10).format(F);
    private static final String IN_20 = LocalDate.now().plusDays(20).format(F);

    private static Route route(String from, String to, String date) {
        return new Route(List.of(new Airport(from)), new Airport(to), date, "1", null);
    }

    private static SearchRequest request(String tripType, List<Route> routes) {
        return new SearchRequest(null, tripType, "2", "1", null, null, routes);
    }

    private static PortalSessionUser user(List<PortalSessionUser.Product> products) {
        return PortalSessionUser.builder().userId(5).agentId("10").branchId("3").agencyCode("AGN1")
                .agencyCurrency("EGP").countryId("1").products(products).roundUpStatus(1).actualDecimalCount(2)
                .build();
    }

    @Test
    void roundTripIsFirstRouteAndItsReverseOnLastDate() {
        FlightSearchQuery query = FlightSearchPortalService.toQuery(request("RoundTrip",
                List.of(route("cai", "dxb", IN_10), route("DXB", "CAI", IN_20))));
        assertThat(query.tripType()).isEqualTo(TripType.ROUND_TRIP);
        assertThat(query.legs()).hasSize(2);
        assertThat(query.legs().get(1).origin()).isEqualTo("DXB");
        assertThat(query.legs().get(1).destination()).isEqualTo("CAI");
        assertThat(query.legs().get(1).date()).isEqualTo(LocalDate.now().plusDays(20));
        assertThat(query.adults()).isEqualTo(2);
        assertThat(query.children()).isEqualTo(1);
        assertThat(query.infants()).isZero();
    }

    @Test
    void frontendSendsNumericTripTypeAndIsoDates() {
        String isoDate = LocalDate.now().plusDays(10).toString();
        FlightSearchQuery oneWay = FlightSearchPortalService.toQuery(request("1",
                List.of(route("CAI", "JED", isoDate))));
        assertThat(oneWay.tripType()).isEqualTo(TripType.ONE_WAY);
        assertThat(oneWay.legs().getFirst().date()).isEqualTo(LocalDate.now().plusDays(10));
        assertThat(FlightSearchPortalService.toQuery(request("2",
                List.of(route("CAI", "JED", IN_10), route("JED", "CAI", IN_20)))).tripType()).isEqualTo(TripType.ROUND_TRIP);
    }

    @Test
    void pastOrUnreadableDateIsLegacyBadRequest() {
        String yesterday = LocalDate.now().minusDays(1).format(F);
        assertThatThrownBy(() -> FlightSearchPortalService.toQuery(request("OneWay",
                List.of(route("CAI", "DXB", yesterday)))))
                .isInstanceOf(LegacyApiException.class).hasMessage("Please Choose Valid Date");
        assertThatThrownBy(() -> FlightSearchPortalService.toQuery(request("OneWay",
                List.of(route("CAI", "DXB", "2027/01/01")))))
                .hasMessage("Please Choose Valid Date");
    }

    @Test
    void unknownTripTypeOrMoreInfantsThanAdultsIsRejected() {
        assertThatThrownBy(() -> FlightSearchPortalService.toQuery(request("Circle",
                List.of(route("CAI", "DXB", IN_10))))).isInstanceOf(LegacyApiException.class);
        assertThatThrownBy(() -> FlightSearchPortalService.toQuery(new SearchRequest(null, "OneWay", "1", "0", "2",
                null, List.of(route("CAI", "DXB", IN_10))))).hasMessage("Invalid number of passengers");
    }

    @Test
    void disabledUntilPricingIsPorted() {
        FlightSearchService search = mock(FlightSearchService.class);
        FlightSearchPortalService service = new FlightSearchPortalService(search, mock(SearchResponseMapper.class), false);
        assertThatThrownBy(() -> service.search(user(List.of(new PortalSessionUser.Product(1, "FL"))),
                request("OneWay", List.of(route("CAI", "DXB", IN_10)))))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(503));
        verifyNoInteractions(search);
    }

    @Test
    void agencyWithoutFlightProductAndAgencyWithoutSuppliers() {
        FlightSearchService search = mock(FlightSearchService.class);
        FlightSearchPortalService service = new FlightSearchPortalService(search, mock(SearchResponseMapper.class), true);
        SearchRequest oneWay = request("OneWay", List.of(route("CAI", "DXB", IN_10)));

        assertThatThrownBy(() -> service.search(user(List.of(new PortalSessionUser.Product(2, "HT"))), oneWay))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));

        when(search.search(any(), any())).thenReturn(new FlightSearchService.Outcome(false, Map.of(), List.of()));
        assertThatThrownBy(() -> service.search(user(List.of(new PortalSessionUser.Product(1, "FL"))), oneWay))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo("No Results");
                });

        when(search.search(any(), any())).thenThrow(new FlightSearchService.TooManySearchesException());
        assertThatThrownBy(() -> service.search(user(List.of(new PortalSessionUser.Product(1, "FL"))), oneWay))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(429));
    }

    @Test
    void preferredAirlinesOfTheFormGoIntoTheQuery() {
        com.odeysys.portal.flight.dto.Filters filters = new com.odeysys.portal.flight.dto.Filters(false, false, false,
                false, false, null, java.util.Arrays.asList(new com.odeysys.portal.flight.dto.PreferredAirline("MS",
                "EgyptAir"), null, new com.odeysys.portal.flight.dto.PreferredAirline(" ", "x"),
                new com.odeysys.portal.flight.dto.PreferredAirline("FZ", "flydubai")));
        FlightSearchQuery query = FlightSearchPortalService.toQuery(new SearchRequest(null, "OneWay", "1", null, null,
                filters, List.of(route("CAI", "DXB", IN_10))));
        assertThat(query.preferredAirlines()).containsExactly("MS", "FZ");
        assertThat(FlightSearchPortalService.toQuery(request("OneWay", List.of(route("CAI", "DXB", IN_10))))
                .preferredAirlines()).isEmpty();
    }
}
