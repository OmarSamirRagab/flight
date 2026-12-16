package com.odeysys.portal.quote.service;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quote.dto.MyQuote;
import com.odeysys.portal.quote.dto.QuoteSearch;
import com.odeysys.portal.quote.repository.MyQuotesRepository;
import com.odeysys.portal.quote.repository.MyQuotesRepository.ProductBlobs;
import com.odeysys.portal.quote.repository.MyQuotesRepository.QuoteRow;
import com.tt.odeysysportal.flight.model.FlightWidget;
import com.ws.services.flight.bean.flightsearch.FlightFare;
import com.ws.services.flight.bean.flightsearch.FlightLegs;
import com.ws.services.flight.bean.flightsearch.FlightOption;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MyQuotesServiceTest {

    private final MyQuotesRepository repository = mock(MyQuotesRepository.class);
    private final MyQuotesService service = new MyQuotesService(repository,
            new SavedOfferMapper(JsonMapper.builder().disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build()));
    private final QuoteSearch search = new QuoteSearch(null, null, null, null, 0, null, null, List.of("-1"));

    private static byte[] serialize(Object value) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        return bytes.toByteArray();
    }

    private static PortalSessionUser user(int agentType) {
        return PortalSessionUser.builder().userId(7).agentId("11").agentType(agentType).build();
    }

    @Test
    void quotesWithTheirSavedFlights() throws Exception {
        FlightWidget widget = new FlightWidget();
        widget.tripType = "OneWay";
        widget.noOfAdults = "1";
        widget.noOfChilds = "";
        FlightOption option = new FlightOption();
        FlightLegs leg = new FlightLegs();
        leg.depDate = "2026-08-31";
        leg.depTime = "01:15:00";
        leg.arrDate = "2026-08-31";
        leg.arrTime = "03:40:00";
        option.flightlegs.add(leg);
        option.flightFare = new FlightFare();
        option.flightFare.odeysysPrice = 100;
        option.flightFare.currency = "EGP";
        when(repository.count(eq("11"), any(), isNull(), isNull(), isNull())).thenReturn(5L);
        when(repository.find(eq("11"), any(), isNull(), isNull(), isNull(), eq(2), eq(10))).thenReturn(List.of(
                new QuoteRow("Q1", null, "John Doe", null, "j@x.com", LocalDateTime.of(2026, 8, 5, 13, 59, 18),
                        LocalDate.of(2026, 8, 31), "Agency", 0, 100.0, "EGP", "FlightSearch", 7, 0,
                        serialize(widget), "+20-100"),
                new QuoteRow("Q2", "Cost", null, null, null, null, null, null, 2, null, null, null, 0, 0,
                        new byte[]{1, 2, 3}, null)));
        when(repository.findProducts(List.of("Q1", "Q2"))).thenReturn(Map.of(
                "Q1", List.of(new ProductBlobs(serialize(option), null)),
                "Q2", List.of(new ProductBlobs(new byte[]{(byte) 0xAC, (byte) 0xED, 0, 5, 0x73}, null))));

        PaginatedResponse<MyQuote> page = service.search(user(0), search, 2, 10);

        assertThat(page.total()).isEqualTo(5);
        MyQuote first = page.payload().getFirst();
        assertThat(first.creationDate()).isEqualTo("2026-08-05 13:59:18.0");
        assertThat(first.travelDate()).isEqualTo("2026-08-31 00:00:00.0");
        assertThat(first.tripType()).isEqualTo("OneWay");
        assertThat(first.mobileNo()).isEqualTo("+20-100");
        assertThat(first.productType()).isZero();
        assertThat(first.flightSearchResponseDto()).hasSize(1);
        assertThat(first.flightSearchResponseDto().getFirst().offers()).hasSize(1);
        MyQuote second = page.payload().get(1);
        assertThat(second.tripType()).isEmpty();
        assertThat(second.creationDate()).isEmpty();
        assertThat(second.mobileNo()).isEmpty();
        assertThat(second.flightSearchResponseDto()).isEmpty();
    }

    @Test
    void staffOtherThanTheAgencyAdminSeeOnlyTheirOwnAndNoPageMeansAll() {
        when(repository.find(any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of());

        service.search(user(2), search, null, 10);

        verify(repository).find("11", search, null, null, 7, 0, 0);
    }

    @Test
    void anInvalidEmailFilterFindsNothing() {
        PaginatedResponse<MyQuote> page = service.search(user(0),
                new QuoteSearch(null, null, null, "abc", 0, null, null, null), 1, 10);

        assertThat(page.payload()).isEmpty();
        verify(repository, never()).count(any(), any(), any(), any(), any());
    }
}
