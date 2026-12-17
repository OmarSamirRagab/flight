package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.client.AncillaryConnector.Bundle;
import com.odeysys.common.flight.client.AncillaryConnector.BundlePrice;
import com.odeysys.common.flight.client.AncillaryConnector.JourneyBundles;
import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.TripType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The fare bundles of a confirmed flight (port of legacy {@code BundleServiceImpl.preGetBundles} for NDC suppliers). */
@Service
@RequiredArgsConstructor
public class BundleService {

    static final String MSG_FAILED = "Unable to load fare bundles for this flight. Please try again.";

    private final NdcSupplierSettings settings;
    private final AncillaryCaller caller;
    private final QuoteSigner signer;

    /** Empty lists when neither the supplier nor the offer has bundles (legacy did not call the supplier then). */
    public ServiceQuote.Bundles bundles(FlightSearchService.Searcher searcher, String token, ConfirmedFlight flight) {
        if (!settings.of(flight.offer().supplierName()).bundle()
                && (flight.flags() == null || !flight.flags().haveBundles())) {
            return new ServiceQuote.Bundles(List.of(), List.of());
        }
        List<JourneyBundles> journeys = caller.call(searcher, flight, List.of(),
                LegacyApiException::conflict, MSG_FAILED, AncillaryConnector::bundles);
        // Legacy: on a round trip the first journey is onward and all others are return.
        boolean roundTrip = flight.tripType() == TripType.ROUND_TRIP;
        List<JourneyBundles> onward = roundTrip ? journeys.stream().limit(1).toList() : journeys;
        List<JourneyBundles> inbound = roundTrip ? journeys.stream().skip(1).toList() : List.of();
        long expiresAt = signer.expiresAt();
        String scope = QuoteSigner.scope(token, searcher.agencyCurrency());
        return new ServiceQuote.Bundles(directions(scope, onward, expiresAt), directions(scope, inbound, expiresAt));
    }

    /** Journeys with the same origin and destination share one entry, as legacy grouped them. */
    private List<ServiceQuote.BundleDirection> directions(String scope, List<JourneyBundles> journeys, long expiresAt) {
        Map<List<String>, List<ServiceQuote.BundleOption>> byRoute = new LinkedHashMap<>();
        for (JourneyBundles journey : journeys) {
            for (Bundle bundle : journey.bundles()) {
                byRoute.computeIfAbsent(Arrays.asList(journey.origin(), journey.destination()),
                        route -> new ArrayList<>()).add(option(scope, journey, bundle, expiresAt));
            }
        }
        return byRoute.entrySet().stream().map(entry -> new ServiceQuote.BundleDirection(entry.getKey().get(0),
                entry.getKey().get(1), entry.getValue())).toList();
    }

    private ServiceQuote.BundleOption option(String scope, JourneyBundles journey, Bundle bundle, long expiresAt) {
        BundlePrice none = new BundlePrice(0, 0, 0);
        BundlePrice adult = bundle.prices().getOrDefault("ADT", none);
        BundlePrice child = bundle.prices().getOrDefault("CHD", none);
        BundlePrice infant = bundle.prices().getOrDefault("INF", none);
        ServiceQuote.BundleMeta unsigned = new ServiceQuote.BundleMeta(adult.total(), adult.tax(), adult.fee(),
                child.total(), child.tax(), child.fee(), infant.total(), infant.tax(), infant.fee(), bundle.code(),
                bundle.name(), journey.origin(), journey.destination(), bundle.includedServices(), journey.journeyId(),
                expiresAt, null);
        return new ServiceQuote.BundleOption(bundle.name(), adult.total(), child.total(), infant.total(),
                bundle.includedServices(), QuoteSignatures.signed(signer, scope, unsigned));
    }
}
