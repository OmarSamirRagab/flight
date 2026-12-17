package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.client.FareCheckConnector;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.ExchangeRateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Extras through the NDC integration service: port of ttesb-tt {@code NDCGetBundlesOperation} (V1 and V2) and
 * {@code NDCGetSeatMapOperation} and {@code NDCGetAncillariesOperation} (V2 only), and of the fare
 * check {@code NDCFareCheckAncillariesOperation}. Legacy sent
 * these calls without a timeout; the credential's fare-confirm timeouts are used.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NdcAncillaryConnector implements AncillaryConnector, FareCheckConnector {

    static final String BUNDLES_V1_PATH = "/api/bundles/GetOfferBundles";
    static final String BUNDLES_V2_PATH = "/api/V2/bundles/GetOfferBundles";
    static final String SEAT_MAP_PATH = "/api/v2/SeatMap/Seat";
    static final String ANCILLARY_PATH = "/api/v2/Ancillary/GetAncillary";
    static final String FARE_CHECK_PATH = "/api/v2/Ancillary/FareCheck";
    static final String MSG_NO_ANCILLARIES = "Ancillaries are not supported for the selected flight.";
    static final String MSG_NO_SEAT_MAP = "The seat map is not supported for the selected flight.";

    private final NdcSupplierCatalog catalog;
    private final NdcIntegrationClient client;
    private final ExchangeRateService exchangeRates;
    private final JsonMapper jsonMapper;

    @Override
    public boolean supports(SupplierAccount account) {
        return catalog.find(account.supplierName()).isPresent();
    }

    @Override
    public Answer<List<JourneyBundles>> bundles(SupplierAccount account, Call call) {
        SupplierOfferState offer = call.offer();
        return post(account, call, NdcShoppingConnector.V2_SUPPLIERS.contains(account.supplierName())
                        ? BUNDLES_V2_PATH : BUNDLES_V1_PATH,
                new NdcAncillaryApi.BundleRequest(call.responseId(), offer.serviceSupplier(), offer.market(),
                        call.offerId()),
                NdcAncillaryApi.BundleResponse.class, response -> mapBundles(response, account, call));
    }

    @Override
    public Answer<SeatMap> seatMap(SupplierAccount account, Call call) {
        if (!NdcShoppingConnector.V2_SUPPLIERS.contains(account.supplierName())) {
            return Answer.rejected(MSG_NO_SEAT_MAP);
        }
        return post(account, call, SEAT_MAP_PATH, extrasRequest(call), NdcAncillaryApi.SeatMapResponse.class,
                response -> NdcSeatMapMapper.map(response, factor(account, call, NdcSeatMapMapper.currency(response))));
    }

    @Override
    public Answer<Ancillaries> ancillaries(SupplierAccount account, Call call, TripType tripType) {
        if (!NdcShoppingConnector.V2_SUPPLIERS.contains(account.supplierName())) {
            return Answer.rejected(MSG_NO_ANCILLARIES);
        }
        return post(account, call, ANCILLARY_PATH, extrasRequest(call), NdcAncillaryApi.AncillaryResponse.class,
                response -> NdcAncillaryMapper.map(response, tripType,
                        factor(account, call, NdcAncillaryMapper.currency(response))));
    }

    @Override
    public boolean supportsFareCheck(SupplierAccount account) {
        return NdcShoppingConnector.V2_SUPPLIERS.contains(account.supplierName());
    }

    @Override
    public Answer<FareCheck> fareCheck(SupplierAccount account, ConfirmedFlight flight, SelectedExtras extras,
                                       String agencyCurrency, String correlationId) {
        SupplierOfferState state = flight.offer().state();
        Call call = new Call(state, null, null, List.of(), agencyCurrency, correlationId);
        Answer<Optional<FareCheck>> answer = post(account, call, FARE_CHECK_PATH, NdcFareCheck.request(flight, extras),
                NdcFareCheck.Response.class, response -> {
                    NdcFareCheck.Offer offer = response.selectedOffer();
                    if (offer == null || offer.offerId() == null || response.responseId() == null
                            || offer.priceDetails() == null || offer.priceDetails().totalAmount() == null) {
                        return Optional.empty();
                    }
                    String currency = offer.priceDetails().totalAmount().currency();
                    BigDecimal rate = rate(account, call, currency).orElseThrow(() -> new NoRateException(currency));
                    return NdcOfferMapper.map(NdcFareCheck.asSearchResponse(response), NdcFareCheck.asOffer(offer),
                                    new NdcOfferMapper.Context(account, state.serviceSupplier(), state.market(),
                                            flight.query(), agencyCurrency, rate, NdcShoppingConnector.NAME,
                                            NdcShoppingConnector.lcc(state.serviceSupplier())))
                            .map(mapped -> new FareCheck(NdcFareCheck.withoutExtras(mapped, offer.priceDetails(),
                                    rate.doubleValue(), flight.offer()), offer.offerId(), response.responseId(),
                                    NdcFareCheck.prices(response), rate.doubleValue()));
                });
        if (answer.value() == null) {
            return new Answer<>(null, answer.rejection(), answer.failure());
        }
        return answer.value().map(Answer::of).orElseGet(() -> Answer.failed("Fare-check answer without a usable offer"));
    }

    /** 1 when nothing has a price. */
    private double factor(SupplierAccount account, Call call, Optional<String> currency) {
        return currency.isEmpty() ? 1 : rate(account, call, currency.get())
                .orElseThrow(() -> new NoRateException(currency.get())).doubleValue();
    }

    private static NdcAncillaryApi.ExtrasRequest extrasRequest(Call call) {
        return new NdcAncillaryApi.ExtrasRequest(call.offer().serviceSupplier(), call.offer().market(),
                call.responseId(), call.offerId(), call.selectedBundles().stream()
                .map(b -> new NdcAncillaryApi.SelectedBundle(b.journeyId(), b.bundleCode())).toList());
    }

    /** The supplier's prices cannot be shown in the agency currency (legacy then showed seats at a rate of 1
     * and no baggage or meals). */
    static class NoRateException extends RuntimeException {
        NoRateException(String currency) {
            super("No exchange rate for " + currency);
        }
    }

    /** A journey without bundles, or without an exchange rate for them, comes back with none (legacy failed). */
    private List<JourneyBundles> mapBundles(NdcAncillaryApi.BundleResponse response, SupplierAccount account,
                                            Call call) {
        if (response.offerJourneys() == null) {
            return List.of();
        }
        List<JourneyBundles> journeys = new ArrayList<>();
        response.offerJourneys().forEach((journeyId, journey) -> {
            List<NdcAncillaryApi.Bundle> bundles = new ArrayList<>(
                    journey.bundleTypes() == null ? List.of() : journey.bundleTypes());
            if (journey.bundleReferences() != null && response.bundleChoices() != null) {
                journey.bundleReferences().stream().map(response.bundleChoices()::get).forEach(bundles::add);
            }
            bundles.removeIf(bundle -> bundle == null || bundle.bundlePrices() == null);
            Optional<String> currency = bundles.stream().flatMap(b -> b.bundlePrices().stream())
                    .map(NdcAncillaryApi.BundlePrice::totalPrice).filter(Objects::nonNull)
                    .map(NdcSearchApi.Money::currency).filter(Objects::nonNull).findFirst();
            Optional<BigDecimal> rate = currency.flatMap(c -> rate(account, call, c));
            if (rate.isEmpty()) {
                log.warn("[NdcAncillaryConnector][mapBundles] {}/{}: journey without bundles or exchange rate ({})",
                        account.supplierName(), account.credentialId(), currency.orElse(null));
                journeys.add(new JourneyBundles(journeyId, journey.origin(), journey.destination(), List.of()));
                return;
            }
            double factor = rate.get().doubleValue();
            journeys.add(new JourneyBundles(journeyId, journey.origin(), journey.destination(),
                    bundles.stream().map(b -> bundle(b, factor)).toList()));
        });
        return journeys;
    }

    private static Bundle bundle(NdcAncillaryApi.Bundle bundle, double rate) {
        Map<String, BundlePrice> prices = new HashMap<>();
        for (NdcAncillaryApi.BundlePrice price : bundle.bundlePrices()) {
            if (price.passengerType() != null) {
                prices.put(price.passengerType(), new BundlePrice(
                        LegacyAmounts.round(amount(price.totalPrice()) * rate),
                        LegacyAmounts.round(amount(price.totalTax()) * rate),
                        LegacyAmounts.round(amount(price.feePrice()) * rate)));
            }
        }
        return new Bundle(bundle.bundleCode(), bundle.bundleName(), bundle.includedServices(), prices);
    }

    private Optional<BigDecimal> rate(SupplierAccount account, Call call, String currency) {
        return exchangeRates.rate(currency, call.agencyCurrency(),
                NdcShoppingConnector.perCredentialRate(call.offer().serviceSupplier(), account.supplierName())
                        ? account.credentialId() : null);
    }

    private static double amount(NdcSearchApi.Money money) {
        return money == null || money.amount() == null ? 0 : money.amount().doubleValue();
    }

    private <R, T> Answer<T> post(SupplierAccount account, Call call, String path, Object request,
                                  Class<R> responseType, Function<R, T> mapper) {
        Optional<String> url = account.credential("NDC_URL");
        if (url.isEmpty()) {
            return Answer.failed("Credential " + account.credentialId() + " has no NDC_URL");
        }
        NdcIntegrationClient.Endpoint endpoint = new NdcIntegrationClient.Endpoint(url.get(),
                account.credential("X_API_KEY").orElse(""), account.credential("CLIENT_ID").orElse(""),
                account.fareConfirmConnectTimeoutMs(), account.fareConfirmReadTimeoutMs());
        try {
            return Answer.of(mapper.apply(client.post(endpoint, path, request, responseType, call.correlationId())));
        } catch (NdcIntegrationClient.NdcCallException e) {
            return agentMessage(e).map(Answer::<T>rejected).orElseGet(() -> Answer.failed(e.getMessage()));
        } catch (NoRateException e) {
            return Answer.failed(e.getMessage());
        } catch (JacksonException e) {
            return Answer.failed("Unreadable answer of " + path + ": " + e.getOriginalMessage());
        }
    }

    /** Legacy {@code ErrorType.getErrorMessagesCombinedNonBooking}: the service message, then the context values. */
    private Optional<String> agentMessage(NdcIntegrationClient.NdcCallException e) {
        if (e.status() == 0 || e.body() == null || e.body().isBlank()) {
            return Optional.empty();
        }
        try {
            NdcSearchApi.ErrorBody body = jsonMapper.readValue(e.body(), NdcSearchApi.ErrorBody.class);
            log.info("[NdcAncillaryConnector][post] NDC {} {}", e.status(), body.errorCode());
            List<String> parts = new ArrayList<>();
            if (body.errorMessage() != null && !body.errorMessage().isEmpty()) {
                parts.add(body.errorMessage());
            }
            if (body.context() != null && !body.context().isEmpty()) {
                parts.add(body.context().stream().map(c -> String.valueOf(c.value())).collect(Collectors.joining(", ")));
            }
            return parts.isEmpty() ? Optional.empty() : Optional.of(String.join("\n", parts));
        } catch (RuntimeException parseError) {
            return Optional.empty();
        }
    }
}
