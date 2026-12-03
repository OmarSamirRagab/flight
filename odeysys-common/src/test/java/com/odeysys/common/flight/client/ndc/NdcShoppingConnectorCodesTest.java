package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SearchCodes;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.ExchangeRateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Deal and promo codes in the NDC search request. */
class NdcShoppingConnectorCodesTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private NdcIntegrationClient client;
    private NdcShoppingConnector connector;

    @BeforeEach
    void setUp() {
        client = mock(NdcIntegrationClient.class);
        connector = new NdcShoppingConnector(new NdcSupplierCatalog(), client, mock(ExchangeRateService.class),
                jsonMapper);
        when(client.post(any(), eq("/api/FlightSearch/Search"), any(), eq(NdcSearchApi.SearchResponse.class), any()))
                .thenReturn(jsonMapper.readValue("{}", NdcSearchApi.SearchResponse.class));
    }

    private NdcSearchApi.SearchRequest send(Map<String, String> extra, SearchCodes codes) {
        Map<String, String> credentials = new HashMap<>(Map.of("NDC_URL", "https://ndc.example/"));
        credentials.putAll(extra);
        SupplierAccount account = new SupplierAccount(7, "NDCGal", 0, 42, "c", "USD", 0, 1, 1, credentials, 1);
        FlightSearchQuery query = new FlightSearchQuery(TripType.ONE_WAY, List.of(new FlightSearchQuery.Leg("CAI",
                "DXB", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
        connector.search(account, query, new ShoppingConnector.Context("EGP", "c").withCodes(codes));
        ArgumentCaptor<NdcSearchApi.SearchRequest> request = ArgumentCaptor.forClass(NdcSearchApi.SearchRequest.class);
        verify(client).post(any(), anyString(), request.capture(), any(), any());
        return request.getValue();
    }

    @Test
    void credentialPromoCodeFirstThenAdminCodesWithoutDuplicates() {
        NdcSearchApi.SearchRequest request = send(Map.of("PROMO_CODE", "CRED"),
                new SearchCodes(List.of("DEAL1", "DEAL1", "DEAL2"), List.of("ADM1", "CRED", "ADM2")));
        assertThat(request.promoCodes()).containsExactly(new NdcSearchApi.Code("CRED"), new NdcSearchApi.Code("ADM1"),
                new NdcSearchApi.Code("ADM2"));
        assertThat(request.dealCode()).containsExactly(new NdcSearchApi.Code("DEAL1"), new NdcSearchApi.Code("DEAL1"),
                new NdcSearchApi.Code("DEAL2"));
    }

    @Test
    void noCodesAreSentAsNull() {
        NdcSearchApi.SearchRequest request = send(Map.of(), SearchCodes.NONE);
        assertThat(request.promoCodes()).isNull();
        assertThat(request.dealCode()).isNull();
    }
}
