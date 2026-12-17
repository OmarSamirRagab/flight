package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.net.SocketTimeoutException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Book-and-hold through the NDC integration service: port of ttesb-tt {@code refactor/operations/NDCBookAndHoldOperation}
 * (V1, passengers and contacts in the request) and {@code v2/operations/NDCBookAndHoldOperation} (V2, the suppliers of
 * {@link NdcShoppingConnector#V2_SUPPLIERS}: add-pax already sent the passengers). The chosen
 * extras go with it (V1: bundles only); {@code bspCommissionType} is null
 * (legacy applied BSP to Amadeus/Galileo only) and {@code correlationId} null in the body, as legacy (it is sent as the
 * header).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NdcHoldConnector implements HoldConnector {

    static final String HOLD_V1_PATH = "/api/FlightBooking/Hold";
    static final String HOLD_V2_PATH = "/api/v2/FlightBooking/Hold";
    /** Legacy {@code IntegrationSupplierErrorMessageResolver.UNC_Z9999_ERROR_CODE}. */
    static final String UNCLASSIFIED_ERROR = "NDC-INT-UNC-Z9999";

    private static final Map<Integer, String> TITLES = Map.of(0, "MR", 1, "MS", 2, "MRS", 3, "MISS", 4, "MSTR");
    private static final Map<Integer, String> GENDERS = Map.of(0, "Male", 1, "Female", 2, "Female", 3, "Female",
            4, "Male");
    private static final Map<Integer, String> PASSENGER_TYPES = Map.of(1, "ADT", 2, "CHD", 3, "INF");
    private static final Map<Integer, String> DOCUMENT_TYPES = Map.of(1, "Passport", 2, "IQAMA", 3, "NationalId");

    private final NdcSupplierCatalog catalog;
    private final NdcIntegrationClient client;
    private final JsonMapper jsonMapper;

    @Override
    public boolean supports(SupplierAccount account) {
        return catalog.find(account.supplierName()).isPresent();
    }

    @Override
    public boolean supportsExtras(SupplierAccount account, SelectedExtras extras) {
        return canCarry(account.supplierName(), extras);
    }

    /** The V1 request has fields for bundles only. */
    static boolean canCarry(String supplierName, SelectedExtras extras) {
        return !extras.hasAncillaries() || isV2(supplierName);
    }

    static boolean isV2(String supplierName) {
        return NdcShoppingConnector.V2_SUPPLIERS.contains(supplierName);
    }

    /**
     * Legacy sent the hold without any timeout ({@code applyTimeOut() == false}); the credential's
     * {@code CONNECTION_TIMEOUT} / {@code READ_TIMEOUT} are used (the default when missing or 0).
     */
    @Override
    public HoldResult hold(SupplierAccount account, HoldCall call) {
        Optional<String> url = account.credential("NDC_URL");
        if (url.isEmpty()) {
            return HoldResult.of(Kind.FAILED, "ERR", "Credential " + account.credentialId() + " has no NDC_URL");
        }
        boolean v2 = isV2(account.supplierName());
        Object request = v2 ? v2Request(call) : v1Request(call);
        NdcIntegrationClient.Endpoint endpoint = new NdcIntegrationClient.Endpoint(url.get(),
                account.credential("X_API_KEY").orElse(""), account.credential("CLIENT_ID").orElse(""),
                account.connectTimeoutMs(), account.readTimeoutMs());
        NdcHoldApi.HoldResponse response;
        try {
            response = client.post(endpoint, v2 ? HOLD_V2_PATH : HOLD_V1_PATH, request, NdcHoldApi.HoldResponse.class,
                    call.correlationId());
        } catch (NdcIntegrationClient.NdcCallException e) {
            return error(e);
        } catch (JacksonException e) {
            return HoldResult.of(Kind.UNCERTAIN, "UNREADABLE", "Unreadable hold answer: " + e.getOriginalMessage());
        }
        return HoldResult.answered(response.pnr(), response.gdsPnr(), response.bookingToken());
    }

    private HoldResult error(NdcIntegrationClient.NdcCallException e) {
        if (e.status() == 0) {
            return timedOut(e) ? HoldResult.of(Kind.UNCERTAIN, "TIMEOUT", e.getMessage())
                    : HoldResult.of(Kind.FAILED, "ERR", e.getMessage());
        }
        if (e.status() >= 200 && e.status() < 300) {
            // An empty 2xx answer: the hold may have been made.
            return HoldResult.of(Kind.UNCERTAIN, "EMPTY", e.getMessage());
        }
        if (e.body() == null || e.body().isBlank()) {
            return HoldResult.of(Kind.FAILED, "ERR", "NDC " + e.status());
        }
        try {
            NdcSearchApi.ErrorBody body = jsonMapper.readValue(e.body(), NdcSearchApi.ErrorBody.class);
            log.info("[NdcHoldConnector][hold] NDC {} {}", e.status(), body.errorCode());
            return HoldResult.of(Kind.REJECTED, body.errorCode(), bookingMessage(body));
        } catch (RuntimeException parseError) {
            return HoldResult.of(Kind.FAILED, "ERR", "NDC " + e.status());
        }
    }

    private static boolean timedOut(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException || t instanceof java.net.http.HttpTimeoutException) {
                return true;
            }
        }
        return false;
    }

    /** Legacy {@code ErrorType.getErrorMessagesCombined} (booking operations). */
    static String bookingMessage(NdcSearchApi.ErrorBody body) {
        String context = null;
        if (body.context() != null) {
            for (NdcSearchApi.ErrorContext c : body.context()) {
                if (c == null) {
                    continue;
                }
                if (c.value() != null && !c.value().trim().isEmpty()) {
                    context = c.value();
                    break;
                }
                if (c.name() != null && !c.name().trim().isEmpty()) {
                    context = c.name();
                    break;
                }
            }
        }
        if (UNCLASSIFIED_ERROR.equals(body.errorCode())) {
            return context != null ? context : body.errorMessage();
        }
        if (body.errorCode() != null && body.errorCode().equals(body.errorMessage())) {
            return context != null ? context : body.errorCode();
        }
        return body.errorMessage();
    }

    static NdcHoldApi.HoldV2Request v2Request(HoldCall call) {
        SupplierOfferState offer = call.offer();
        return new NdcHoldApi.HoldV2Request(offer.serviceSupplier(), offer.market(), call.fareConfirmResponseId(),
                bundles(call.extras()), call.selectedOfferId(), null, null,
                NdcFareCheck.services(call.extras()), NdcFareCheck.seats(call.extras()), call.sendEmailNotification());
    }

    /**
     * Legacy V1 {@code prepareSupplierRequest}: references are positions; contact phone after legacy
     * {@code fixPhoneNumber} ("+" and digits); the placeholder address legacy {@code populatePassengerInfoAndAdress}
     * set; the infant's {@code parentPaxRefId} its adult's reference (legacy matched names and e-mails, which failed
     * when the e-mail was replaced by the agent's).
     */
    static NdcHoldApi.HoldV1Request v1Request(HoldCall call) {
        SupplierOfferState offer = call.offer();
        Map<String, NdcPassengerApi.BookPassenger> passengers = new LinkedHashMap<>();
        Map<String, NdcPassengerApi.Contact> contacts = new LinkedHashMap<>();
        Map<Integer, String> refBySequence = new HashMap<>();
        List<PassengerInput> list = call.passengers();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).sequence() != null) {
                refBySequence.put(list.get(i).sequence(), String.valueOf(i));
            }
        }
        for (int i = 0; i < list.size(); i++) {
            PassengerInput p = list.get(i);
            String ref = String.valueOf(i);
            NdcPassengerApi.Name name = new NdcPassengerApi.Name(p.firstName(), "", p.lastName());
            String gender = p.title() == null ? "None" : GENDERS.getOrDefault(p.title(), "None");
            String dob = p.dob() == null ? null : p.dob().toString();
            PassengerInput.Document document = p.document();
            NdcPassengerApi.TravelDocument travelDocument = new NdcPassengerApi.TravelDocument(name, p.nationality(),
                    document == null || document.expirationDate() == null ? null : document.expirationDate().toString(),
                    null, document == null ? null : document.id(),
                    document == null || document.type() == null ? null : DOCUMENT_TYPES.getOrDefault(document.type(), "None"),
                    gender, p.nationality(), dob, p.nationality());
            passengers.put(ref, new NdcPassengerApi.BookPassenger(
                    p.title() == null ? "None" : TITLES.getOrDefault(p.title(), "None"), name, dob, gender,
                    p.passengerType() == null ? "None" : PASSENGER_TYPES.getOrDefault(p.passengerType(), "None"),
                    ref, travelDocument, p.assignedTo() == null ? null : refBySequence.get(p.assignedTo()),
                    p.nationality(), p.nationality(), null, null));
            String email = call.contactEmail() != null ? call.contactEmail() : p.email();
            contacts.put(ref, new NdcPassengerApi.Contact(email, new NdcPassengerApi.Phone(
                    NdcPassengerConnector.PHONE_TYPE, digits(p.phoneCode(), true), digits(p.phoneNumber(), false)),
                    NdcPassengerConnector.PLACEHOLDER_ADDRESS));
        }
        return new NdcHoldApi.HoldV1Request(offer.serviceSupplier(), offer.market(), call.fareConfirmResponseId(),
                passengers, contacts, bundles(call.extras()), call.selectedOfferId(), null, null);
    }

    private static List<NdcAncillaryApi.SelectedBundle> bundles(SelectedExtras extras) {
        return extras.bundles().stream().map(b -> new NdcAncillaryApi.SelectedBundle(b.flightId(), b.bundleCode()))
                .toList();
    }

    /** Legacy {@code fixPhoneNumber}: digits only, the code with "+"; untouched when code or number is missing. */
    private static String digits(String value, boolean code) {
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("\\D", "");
        return code ? "+" + digits : digits;
    }
}
