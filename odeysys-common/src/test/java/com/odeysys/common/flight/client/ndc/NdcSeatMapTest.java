package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.AncillaryConnector.Answer;
import com.odeysys.common.flight.client.AncillaryConnector.Call;
import com.odeysys.common.flight.client.AncillaryConnector.SeatCell;
import com.odeysys.common.flight.client.AncillaryConnector.SeatMap;
import com.odeysys.common.flight.client.AncillaryConnector.SeatRow;
import com.odeysys.common.flight.client.AncillaryConnector.SeatSegment;
import com.odeysys.common.flight.client.AncillaryConnector.SelectedBundle;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.service.ExchangeRateService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NdcSeatMapTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Call CALL = new Call(new SupplierOfferState("ndc", "FlyNas", "EGY", "s", "O", List.of("J1")),
            "resp-P", "OFF-P", List.of(new SelectedBundle("J1", "B1")), "EGP", "corr");
    private static final String ANSWER = """
            {"offerId":"OFF-S","responseId":"resp-S",
             "flightSegments":{"SEG1":{"origin":"CAI","destination":"JED","departureDateTime":"2027-01-10T08:00:00",
               "flightTime":120,"operatingCarrierCode":"XY","operatingFlightNumber":"","marketingFlightNumber":"100"}},
             "passengersDetails":{"T1":{"documentNumber":"A1","passengersSeatMapAvailability":
               {"SEG1":{"Main":["1A"],"Upper":["9A"]}}}},
             "seatMapDetails":{"SEG1":{"cabinLayoutsByDeck":{"Main":{"zones":[
                {"zoneId":"Z1","cabinClass":"ECONOMY","columns":["A",null,"B"]}]}},
              "rows":[{"rowNumber":2,"deck":"Main","zoneId":"Z1","cells":[{"cellCategory":"Lavatory"}]},
               {"rowNumber":1,"deck":"Main","zoneId":"Z1","cells":[
                {"cellCategory":"Aisle"},
                {"cellCategory":"Seat","column":"A","cellDetails":{"cellID":"c1","cellCode":"1A",
                  "cellAvailability":"AvailablePaid","seatPriceDetailsByPassenger":
                   {"T1":{"totalPrice":{"amount":10.333,"currency":"SAR"}}},
                  "cellCharacteristics":[{"padisCode":"E"},{"padisCode":"W","description":"Window"}]}},
                {"cellCategory":"Seat","column":"B","cellDetails":{"cellID":"c2","cellCode":"1B",
                  "cellAvailability":"Occupied","seatPriceDetails":{"totalPrice":{"amount":5,"currency":"SAR"}}}}]}]}}}
            """;

    private final NdcIntegrationClient client = mock(NdcIntegrationClient.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final NdcAncillaryConnector connector = new NdcAncillaryConnector(new NdcSupplierCatalog(), client, rates,
            JSON);

    private static SupplierAccount account(String supplier) {
        return new SupplierAccount(5, supplier, 2, 42, "c", "SAR", 0, 1, 1, Map.of("NDC_URL", "https://ndc.example"));
    }

    private void answers() {
        when(client.post(any(), eq("/api/v2/SeatMap/Seat"), any(), eq(NdcAncillaryApi.SeatMapResponse.class),
                eq("corr"))).thenReturn(JSON.readValue(ANSWER, NdcAncillaryApi.SeatMapResponse.class));
    }

    @Test
    void mapsRowsPricesAndAvailability() {
        answers();
        when(rates.rate("SAR", "EGP", null)).thenReturn(Optional.of(new BigDecimal("13")));

        SeatMap map = connector.seatMap(account("FlyNas"), CALL).value();

        assertThat(map.offerId()).isEqualTo("OFF-S");
        assertThat(map.passengers().get("T1").documentNumber()).isEqualTo("A1");
        assertThat(map.passengers().get("T1").seatsBySegment()).isEqualTo(Map.of("SEG1", Set.of("1A", "9A")));
        SeatSegment segment = map.segments().getFirst();
        assertThat(segment.flightNumber()).isEqualTo("100");
        assertThat(segment.flightTime()).isEqualTo("120");
        List<SeatRow> rows = segment.decks().getFirst().zones().getFirst().rows();
        assertThat(rows).extracting(SeatRow::number).containsExactly(1, 2);
        assertThat(rows.getLast().seats()).isEmpty();
        assertThat(rows.getFirst().seats().get("A")).isEqualTo(new SeatCell("c1", "1A", "AvailablePaid",
                List.of("E", "Window"), Map.of("T1", 134.33), null));
        // An occupied seat has no price.
        assertThat(rows.getFirst().seats().get("B")).isEqualTo(new SeatCell("c2", "1B", "Occupied", List.of(),
                Map.of(), null));

        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(client).post(any(), any(), request.capture(), any(), any());
        assertThat(JSON.writeValueAsString(request.getValue())).isEqualTo("{\"supplier\":\"FlyNas\","
                + "\"credentialsSelector\":\"EGY\",\"responseId\":\"resp-P\",\"selectedOfferId\":\"OFF-P\","
                + "\"selectedBundles\":[{\"journeyKey\":\"J1\",\"selectedBundleCode\":\"B1\"}]}");
    }

    @Test
    void withoutExchangeRateThereIsNoSeatMap() {
        answers();
        when(rates.rate("SAR", "EGP", null)).thenReturn(Optional.empty());
        Answer<SeatMap> answer = connector.seatMap(account("FlyNas"), CALL);
        assertThat(answer.value()).isNull();
        assertThat(answer.failure()).isEqualTo("No exchange rate for SAR");
    }

    @Test
    void suppliersOfTheOldFlowHaveNoSeatMap() {
        assertThat(connector.seatMap(account("Nesma"), CALL).rejection())
                .isEqualTo("The seat map is not supported for the selected flight.");
        verifyNoInteractions(client);
    }
}
