package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Function;

/**
 * One supplier call for the extras of a confirmed flight. The offer and response ids are the server's latest ones; the
 * ids the browser sends back are not read (legacy used them).
 */
@Slf4j
@Component
class AncillaryCaller {

    static final String MSG_NOT_SUPPORTED = "Extra services are not supported for the selected flight.";

    private final SupplierAccountRepository accounts;
    private final List<AncillaryConnector> connectors;

    AncillaryCaller(SupplierAccountRepository accounts, List<AncillaryConnector> connectors) {
        this.accounts = accounts;
        this.connectors = List.copyOf(connectors);
    }

    @FunctionalInterface
    interface Operation<T> {
        AncillaryConnector.Answer<T> call(AncillaryConnector connector, SupplierAccount account,
                                          AncillaryConnector.Call call);
    }

    /**
     * @param rejected      the error for a refusal of the supplier, made from its reason
     * @param failedMessage 400 {@code ExcDto} when there is no usable answer (legacy answered an empty quote then, so
     *                      the agent was told that nothing is sold)
     */
    <T> T call(FlightSearchService.Searcher searcher, ConfirmedFlight flight,
               List<AncillaryConnector.SelectedBundle> bundles,
               Function<String, ? extends RuntimeException> rejected, String failedMessage, Operation<T> operation) {
        SupplierAccount account = account(searcher, flight);
        AncillaryConnector connector = connectors.stream().filter(c -> c.supports(account)).findFirst().orElse(null);
        if (connector == null || flight.offer().state() == null) {
            throw LegacyApiException.conflict(MSG_NOT_SUPPORTED);
        }
        String offerId = flight.currentOfferId() != null ? flight.currentOfferId() : flight.confirmedOfferId();
        AncillaryConnector.Answer<T> answer = operation.call(connector, account, new AncillaryConnector.Call(
                flight.offer().state(), flight.currentResponseIdOrConfirmed(), offerId, bundles,
                searcher.agencyCurrency(), searcher.correlationId()));
        if (answer.rejection() != null) {
            throw rejected.apply(answer.rejection());
        }
        if (answer.failure() != null) {
            log.warn("[AncillaryCaller][call] {}/{}: {}", account.supplierName(), account.credentialId(),
                    answer.failure());
            throw LegacyApiException.badRequest(failedMessage);
        }
        return answer.value();
    }

    SupplierAccount account(FlightSearchService.Searcher searcher, ConfirmedFlight flight) {
        return accounts.findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId()).stream()
                .filter(a -> a.credentialId() == flight.offer().credentialId()).findFirst()
                .orElseThrow(ConfirmedFlightLoader::gone);
    }
}
