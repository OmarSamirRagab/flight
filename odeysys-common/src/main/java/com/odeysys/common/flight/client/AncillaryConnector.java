package com.odeysys.common.flight.client;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;

import java.util.List;
import java.util.Map;

/** Extras the supplier sells with a confirmed offer. Read-only calls: nothing is booked. */
public interface AncillaryConnector {

    boolean supports(SupplierAccount account);

    Answer<List<JourneyBundles>> bundles(SupplierAccount account, Call call);

    /**
     * @param responseId     supplier response id of the latest step
     * @param offerId        supplier offer id of the latest step
     * @param agencyCurrency prices are converted to it
     */
    record Call(SupplierOfferState offer, String responseId, String offerId, List<SelectedBundle> selectedBundles,
                String agencyCurrency, String correlationId) {
    }

    /** @param journeyId the supplier's journey id */
    record SelectedBundle(String journeyId, String bundleCode) {
    }

    /**
     * @param rejection the supplier's reason when it refused the call (shown to the agent), else null
     * @param failure   why there is no usable answer (for the log), else null
     */
    record Answer<T>(T value, String rejection, String failure) {

        public static <T> Answer<T> of(T value) {
            return new Answer<>(value, null, null);
        }

        public static <T> Answer<T> rejected(String reason) {
            return new Answer<>(null, reason, null);
        }

        public static <T> Answer<T> failed(String reason) {
            return new Answer<>(null, null, reason);
        }
    }

    /** The bundles of one journey, in the supplier's journey order. */
    record JourneyBundles(String journeyId, String origin, String destination, List<Bundle> bundles) {
    }

    /** @param prices by passenger type code ({@code ADT}, {@code CHD}, {@code INF}) */
    record Bundle(String code, String name, List<String> includedServices, Map<String, BundlePrice> prices) {
    }

    /** One passenger, agency currency, not rounded (as legacy). */
    record BundlePrice(double total, double tax, double fee) {
    }
}
