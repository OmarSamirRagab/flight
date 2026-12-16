package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.AncillaryConnector.Answer;
import com.odeysys.common.flight.client.AncillaryConnector.BundlePrice;
import com.odeysys.common.flight.client.AncillaryConnector.Call;
import com.odeysys.common.flight.client.AncillaryConnector.JourneyBundles;
import com.odeysys.common.flight.client.AncillaryConnector.SelectedBundle;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.service.ExchangeRateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NdcAncillaryConnectorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SupplierOfferState STATE = new SupplierOfferState("ndc", "FlyNas", "EGY", "search-resp",
            "OFF-C", List.of("J1"));
    private static final Call CALL = new Call(STATE, "resp-P", "OFF-P", List.of(new SelectedBundle("J1", "B1")),
            "EGP", "corr");

    private final NdcIntegrationClient client = mock(NdcIntegrationClient.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final NdcAncillaryConnector connector = new NdcAncillaryConnector(new NdcSupplierCatalog(), client, rates,
            JSON);

    private static SupplierAccount account(String supplier) {
        return new SupplierAccount(5, supplier, 2, 42, "c", "SAR", 0, 1000, 2000,
                Map.of("NDC_URL", "https://ndc.example/", "X_API_KEY", "k", "CLIENT_ID", "c"), 2, 3000, 4000);
    }

    private <T> void answers(String path, Class<T> type, String json) {
        when(client.post(any(), eq(path), any(), eq(type), eq("corr"))).thenReturn(JSON.readValue(json, type));
    }

    private String sentJson() {
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(client).post(any(), any(), request.capture(), any(), any());
        return JSON.writeValueAsString(request.getValue());
    }

    @BeforeEach
    void setUp() {
        when(rates.rate("SAR", "EGP", null)).thenReturn(Optional.of(new BigDecimal("13")));
        when(rates.rate("SAR", "EGP", 42)).thenReturn(Optional.of(new BigDecimal("14")));
    }

    @Test
    void bundlesAreResolvedConvertedAndKeptInJourneyOrder() {
        answers("/api/V2/bundles/GetOfferBundles", NdcAncillaryApi.BundleResponse.class, """
                {"offerJourneys":{"J9":{"origin":"CAI","destination":"JED","bundleReferences":["B1","GONE"]},
                  "J1":{"origin":"JED","destination":"CAI","bundleReferences":[]}},
                 "bundleChoices":{"B1":{"bundleCode":"PLUS","bundleName":"Plus","includedServices":["Bag"],
                  "bundlePrices":[{"passengerType":"ADT","totalPrice":{"amount":10.5,"currency":"SAR"},
                   "totalTax":{"amount":1,"currency":"SAR"},"feePrice":null}]}}}""");

        Answer<List<JourneyBundles>> answer = connector.bundles(account("FlyNas"), CALL);

        assertThat(answer.value()).hasSize(2);
        JourneyBundles first = answer.value().getFirst();
        assertThat(first.journeyId()).isEqualTo("J9");
        assertThat(first.bundles()).singleElement().satisfies(bundle -> {
            assertThat(bundle.code()).isEqualTo("PLUS");
            assertThat(bundle.prices()).containsExactly(Map.entry("ADT", new BundlePrice(136.5, 13, 0)));
        });
        assertThat(answer.value().getLast().bundles()).isEmpty();
        assertThat(sentJson()).isEqualTo("{\"fareConfirmResponseId\":\"resp-P\",\"supplier\":\"FlyNas\","
                + "\"credentialsSelector\":\"EGY\",\"selectedOfferId\":\"OFF-P\"}");
    }

    @Test
    void olderSuppliersUseTheV1PathAndSomeThePerCredentialRate() {
        answers("/api/bundles/GetOfferBundles", NdcAncillaryApi.BundleResponse.class, "{\"offerJourneys\":{}}");
        assertThat(connector.bundles(account("NDCGal"), CALL).value()).isEmpty();

        answers("/api/V2/bundles/GetOfferBundles", NdcAncillaryApi.BundleResponse.class, """
                {"offerJourneys":{"J":{"origin":"A","destination":"B","bundleReferences":["B1"]}},"BundleChoices":
                 {"B1":{"bundlePrices":[{"passengerType":"CHD","totalPrice":{"amount":1,"currency":"SAR"}}]}}}""");
        assertThat(connector.bundles(account("FlyNasKSA"), CALL).value().getFirst().bundles().getFirst().prices())
                .containsEntry("CHD", new BundlePrice(14, 0, 0));
    }

    @Test
    void refusalsCarryTheSupplierReasonAndTimeoutsDoNot() {
        doThrow(new NdcIntegrationClient.NdcCallException(409, "{\"errorCode\":\"E\",\"errorMessage\":\"Offer expired\","
                + "\"context\":[{\"name\":\"n\",\"value\":\"v\"}]}", "x", null))
                .when(client).post(any(), any(), any(), any(), any());
        assertThat(connector.bundles(account("FlyNas"), CALL).rejection()).isEqualTo("Offer expired\nv");

        doThrow(new NdcIntegrationClient.NdcCallException(0, null, "timeout", null))
                .when(client).post(any(), any(), any(), any(), any());
        Answer<?> failed = connector.bundles(account("FlyNas"), CALL);
        assertThat(failed.rejection()).isNull();
        assertThat(failed.failure()).isEqualTo("timeout");
    }
}
