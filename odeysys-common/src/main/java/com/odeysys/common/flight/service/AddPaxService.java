package com.odeysys.common.flight.service;

import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.ValidationException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.client.PassengerConnector;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Registers the passengers of a confirmed flight with the supplier (port of legacy
 * {@code PaxServiceImpl.preGetAddPaxResponse}): travel documents checked for international trips, the supplier called
 * with the confirmed offer and the latest response id, and the answer kept as the flight's current offer identity.
 */
@Slf4j
@Service
public class AddPaxService {

    /** Legacy {@code PassengerTravelDocumentValidator}. */
    static final String ERR_TRAVEL_DOCUMENT_REQUIRED =
            "Travel document details are required for all passengers on international flights";
    static final String MSG_NOT_SUPPORTED = "Adding passengers is not supported for the selected flight.";
    static final String MSG_FAILED = "Adding passengers failed, please try again.";

    private final SupplierAccountRepository accounts;
    private final List<PassengerConnector> connectors;
    private final PassengerStepRepository repository;
    private final FlightTokenStore tokenStore;

    public AddPaxService(SupplierAccountRepository accounts, List<PassengerConnector> connectors,
                         PassengerStepRepository repository, FlightTokenStore tokenStore) {
        this.accounts = accounts;
        this.connectors = List.copyOf(connectors);
        this.repository = repository;
        this.tokenStore = tokenStore;
    }

    /** The supplier's new offer identity, also stored with the flight. */
    public record Outcome(String addPassengerDetailsOfferId, String responseId) {
    }

    public Outcome addPassengers(FlightSearchService.Searcher searcher, String token, ConfirmedFlight flight,
                                 List<PassengerInput> passengers) {
        checkTravelDocuments(flight.query(), passengers);
        SupplierAccount account = accounts.findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId())
                .stream().filter(a -> a.credentialId() == flight.offer().credentialId()).findFirst()
                .orElseThrow(ConfirmedFlightLoader::gone);
        Optional<PassengerConnector> connector = connectors.stream().filter(c -> c.supportsAddPax(account)).findFirst();
        if (connector.isEmpty() || flight.offer().state() == null) {
            throw LegacyApiException.conflict(MSG_NOT_SUPPORTED);
        }
        PassengerConnector.AddPaxResult result = connector.get().addPassengers(account, flight.offer().state(),
                flight.currentResponseIdOrConfirmed(), flight.confirmedOfferId(), passengers, searcher.correlationId());
        if (result.rejection() != null) {
            // Legacy BadRequestExc(errorMsg): 400 ExcDto with the supplier's reason.
            throw LegacyApiException.badRequest(result.rejection());
        }
        if (result.failure() != null) {
            log.warn("[AddPaxService][addPassengers] {}/{}: {}", account.supplierName(), account.credentialId(),
                    result.failure());
            throw LegacyApiException.conflict(MSG_FAILED);
        }
        if (!tokenStore.update(token, flight.withCurrentIdentity(result.offerId(), result.responseId()),
                searcher.agencyCode(), searcher.userId())) {
            throw ConfirmedFlightLoader.gone();
        }
        log.info("[AddPaxService][addPassengers] agency={} supplier={} passengers={}", searcher.agencyCode(),
                account.supplierName(), passengers.size());
        return new Outcome(result.offerId(), result.responseId());
    }

    /** Travel documents are required on international trips (also by the ssr-quote and seat-map steps). */
    void checkTravelDocuments(FlightSearchQuery query, List<PassengerInput> passengers) {
        if (PassengerDetailsService.documentAllowed(query, repository.airportCountries(airports(query)))) {
            validateTravelDocuments(passengers);
        }
    }

    /**
     * Legacy {@code PassengerTravelDocumentValidator}: type, id and expiration date of every passenger; every missing
     * field of every passenger in one 422 {@code ApiError}.
     */
    static void validateTravelDocuments(List<PassengerInput> passengers) {
        List<ErrorDetail> missing = new ArrayList<>();
        for (int i = 0; i < passengers.size(); i++) {
            PassengerInput passenger = passengers.get(i);
            if (passenger == null) {
                continue;
            }
            PassengerInput.Document document = passenger.document();
            if (document == null || document.type() == null) {
                missing.add(ErrorDetail.of("passengers[" + i + "].document.type", "DOCUMENT_TYPE_REQUIRED",
                        "Travel document type is required"));
            }
            if (document == null || document.id() == null || document.id().isBlank()) {
                missing.add(ErrorDetail.of("passengers[" + i + "].document.id", "DOCUMENT_ID_REQUIRED",
                        "Travel document ID is required"));
            }
            if (document == null || document.expirationDate() == null) {
                missing.add(ErrorDetail.of("passengers[" + i + "].document.expirationDate",
                        "DOCUMENT_EXPIRATION_DATE_REQUIRED", "Travel document expiration date is required"));
            }
        }
        if (!missing.isEmpty()) {
            throw (ValidationException) new ValidationException(ERR_TRAVEL_DOCUMENT_REQUIRED).addDetails(missing);
        }
    }

    private static Set<String> airports(FlightSearchQuery query) {
        Set<String> codes = new HashSet<>();
        query.legs().forEach(leg -> {
            codes.add(leg.origin());
            codes.add(leg.destination());
        });
        codes.remove(null);
        return codes;
    }
}
