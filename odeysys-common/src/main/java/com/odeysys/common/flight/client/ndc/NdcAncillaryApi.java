package com.odeysys.common.flight.client.ndc;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/** JSON of the NDC integration service's bundle calls (legacy {@code ServiceQuoteRequestDto / ServiceQuoteResponseDto}). */
final class NdcAncillaryApi {

    private NdcAncillaryApi() {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record BundleRequest(String fareConfirmResponseId, String supplier, String credentialsSelector,
                         String selectedOfferId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BundleResponse(Map<String, JourneyBundles> offerJourneys,
                          @JsonAlias("BundleChoices") Map<String, Bundle> bundleChoices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record JourneyBundles(String origin, String destination, List<String> bundleReferences, List<Bundle> bundleTypes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Bundle(String bundleCode, String bundleName, List<BundlePrice> bundlePrices, List<String> includedServices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BundlePrice(String passengerType, NdcSearchApi.Money totalPrice, NdcSearchApi.Money totalTax,
                       NdcSearchApi.Money feePrice) {
    }
}
