package com.odeysys.common.flight.model;

import java.util.List;

/**
 * What a connector needs to continue with an offer (fare confirmation, booking). Kept on the server with the
 * offer; legacy sent it to the browser as {@code metadata} and trusted it when it came back.
 *
 * @param connector       which connector made the offer (e.g. {@code ndc})
 * @param serviceSupplier supplier name the connector's service knows (NDC service {@code supplier})
 * @param market          credentials selector of that service (NDC service {@code credentialsSelector})
 * @param responseId      supplier search response id
 * @param offerId         supplier offer id
 * @param journeyIds      supplier journey ids of the offer, in journey order
 */
public record SupplierOfferState(String connector, String serviceSupplier, String market, String responseId,
                                 String offerId, List<String> journeyIds) {

    public SupplierOfferState {
        journeyIds = List.copyOf(journeyIds);
    }
}
