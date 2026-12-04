package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.PassengerConnector;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Add-pax through the NDC integration service V2 (port of legacy {@code PaxServiceImpl.getAddPaxResponse},
 * {@code PassengerMapper.toObject}, {@code AddPaxRequestMapper} and ttesb-tt {@code v2/operations/NDCAddPaxOperation}
 * with its {@code BookPassengerTypeMapper}, {@code ContactTypeMapper} and {@code TravelDocumentTypeMapper}). Only the
 * suppliers of the V2 flow have it (legacy {@code resolveVersion}: ancillary flow or seat map).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NdcPassengerConnector implements PassengerConnector {

    static final String ADD_PAX_PATH = "/api/v2/Passenger/AddPassengerDetails";
    /** Legacy {@code Constants.PERSONAL_TYPE}. */
    static final String PHONE_TYPE = "Personal";
    /**
     * Legacy {@code AddPaxRequestMapper.fillAddressDetail} put this placeholder address (FlyDubai head office) on every
     * passenger's contact, and {@code ContactTypeMapper} sent it as the contact address. It is kept because the
     * service contract (legacy {@code ContactType.address}, a commented-out {@code @NotNull}) cannot be checked from
     * here: dropping it could make the service refuse the passengers.
     */
    static final NdcPassengerApi.Address PLACEHOLDER_ADDRESS = new NdcPassengerApi.Address("FZ HQ", "FZ HQ", "DUBAI",
            "AE");

    /** Legacy {@code TypeTitle} code to the service {@code Title} and {@code Gender}. */
    private static final Map<Integer, String[]> TITLES = Map.of(
            0, new String[]{"MR", "Male"}, 1, new String[]{"MS", "Female"}, 2, new String[]{"MRS", "Female"},
            3, new String[]{"MISS", "Female"}, 4, new String[]{"MSTR", "Male"}, 5, new String[]{"INFANT", "None"});
    private static final Map<Integer, String> PASSENGER_TYPES = Map.of(1, "ADT", 2, "CHD", 3, "INF");
    private static final Map<Integer, String> DOCUMENT_TYPES = Map.of(1, "Passport", 2, "IQAMA", 3, "NationalId");

    private final NdcSupplierCatalog catalog;
    private final NdcIntegrationClient client;
    private final JsonMapper jsonMapper;

    @Override
    public boolean supportsAddPax(SupplierAccount account) {
        return catalog.find(account.supplierName()).isPresent()
                && NdcShoppingConnector.V2_SUPPLIERS.contains(account.supplierName());
    }

    /**
     * Legacy sent this call without a timeout; the credential's fare-confirm timeouts are used instead (a null or 0
     * column means the default), so a hanging service cannot hold the request forever.
     */
    @Override
    public AddPaxResult addPassengers(SupplierAccount account, SupplierOfferState offer, String responseId,
                                      String selectedOfferId, List<PassengerInput> passengers, String correlationId) {
        Optional<String> url = account.credential("NDC_URL");
        if (url.isEmpty()) {
            return AddPaxResult.failed("Credential " + account.credentialId() + " has no NDC_URL");
        }
        NdcPassengerApi.PaxRequest request = request(offer.serviceSupplier(), offer.market(), responseId,
                selectedOfferId, passengers);
        NdcIntegrationClient.Endpoint endpoint = new NdcIntegrationClient.Endpoint(url.get(),
                account.credential("X_API_KEY").orElse(""), account.credential("CLIENT_ID").orElse(""),
                account.fareConfirmConnectTimeoutMs(), account.fareConfirmReadTimeoutMs());
        NdcPassengerApi.PaxResponse response;
        try {
            response = client.post(endpoint, ADD_PAX_PATH, request, NdcPassengerApi.PaxResponse.class, correlationId);
        } catch (NdcIntegrationClient.NdcCallException e) {
            return error(e);
        } catch (JacksonException e) {
            return AddPaxResult.failed("Unreadable add-pax answer: " + e.getOriginalMessage());
        }
        if (response.offerId() == null || response.offerId().isBlank()) {
            return AddPaxResult.failed("Add-pax answer without offer id");
        }
        return new AddPaxResult(response.offerId(), response.responseId(), null, null);
    }

    /**
     * Legacy {@code NDCOperation.handleCallingError}: an error answer with a JSON body gives the service message, then
     * the context values (legacy {@code ErrorType.getErrorMessagesCombinedNonBooking}); anything else has no message
     * for the agent.
     */
    private AddPaxResult error(NdcIntegrationClient.NdcCallException e) {
        if (e.status() == 0 || e.body() == null || e.body().isBlank()) {
            return AddPaxResult.failed(e.getMessage());
        }
        try {
            NdcSearchApi.ErrorBody body = jsonMapper.readValue(e.body(), NdcSearchApi.ErrorBody.class);
            StringBuilder message = new StringBuilder();
            if (body.errorMessage() != null && !body.errorMessage().isEmpty()) {
                message.append(body.errorMessage());
            }
            if (body.context() != null && !body.context().isEmpty()) {
                if (!message.isEmpty()) {
                    message.append('\n');
                }
                message.append(body.context().stream().map(NdcSearchApi.ErrorContext::value)
                        .map(String::valueOf).collect(Collectors.joining(", ")));
            }
            log.info("[NdcPassengerConnector][addPassengers] NDC {} {}", e.status(), body.errorCode());
            return message.isEmpty() ? AddPaxResult.failed("NDC " + e.status()) : AddPaxResult.rejected(message.toString());
        } catch (RuntimeException parseError) {
            return AddPaxResult.failed("NDC " + e.status());
        }
    }

    /** Legacy {@code NDCAddPaxOperation.prepareSupplierRequest}: references are the positions in the request. */
    static NdcPassengerApi.PaxRequest request(String supplier, String market, String responseId,
                                              String selectedOfferId, List<PassengerInput> passengers) {
        Map<String, NdcPassengerApi.BookPassenger> passengerMap = new LinkedHashMap<>();
        Map<String, NdcPassengerApi.Contact> contactMap = new LinkedHashMap<>();
        Map<Integer, PassengerInput> bySequence = new HashMap<>();
        passengers.forEach(p -> bySequence.put(p.sequence() == null ? 0 : p.sequence(), p));
        Map<String, String> refByName = new HashMap<>();
        for (int i = 0; i < passengers.size(); i++) {
            PassengerInput p = passengers.get(i);
            String refId = String.valueOf(i);
            NdcPassengerApi.Contact contact = contact(p);
            NdcPassengerApi.BookPassenger pax = passenger(p, refId, parentName(p, bySequence));
            passengerMap.put(refId, pax);
            contactMap.put(refId, contact);
            refByName.put(pax.name().first() + " " + pax.name().last() + "-"
                    + (contact.email() == null ? "" : contact.email()), refId);
        }
        // Legacy replaceParentPaxRefIds: the infant's adult as "first last-email" becomes that adult's reference.
        passengerMap.replaceAll((refId, pax) -> pax.parentPaxRefId() == null || pax.parentPaxRefId().isEmpty()
                || !refByName.containsKey(pax.parentPaxRefId()) ? pax
                : new NdcPassengerApi.BookPassenger(pax.title(), pax.name(), pax.birthDate(), pax.gender(),
                pax.passengerTypeCode(), pax.contactRefId(), pax.travelDocument(), refByName.get(pax.parentPaxRefId()),
                pax.nationality(), pax.residentCountry(), null, null));
        return new NdcPassengerApi.PaxRequest(supplier, market, responseId, selectedOfferId, passengerMap, contactMap);
    }

    /** Legacy {@code PassengerMapper.toList}: the adult the infant is assigned to, as "first last-email" (raw values). */
    private static String parentName(PassengerInput p, Map<Integer, PassengerInput> bySequence) {
        if (p.assignedTo() == null) {
            return null;
        }
        PassengerInput parent = bySequence.get(p.assignedTo());
        return parent == null ? null : parent.firstName() + " " + parent.lastName() + "-" + parent.email();
    }

    private static NdcPassengerApi.BookPassenger passenger(PassengerInput p, String refId, String parentName) {
        String[] title = p.title() == null ? null : TITLES.get(p.title());
        String titleName = title == null ? "None" : title[0];
        String gender = title == null ? "None" : title[1];
        NdcPassengerApi.Name name = new NdcPassengerApi.Name(trim(p.firstName()), "", trim(p.lastName()));
        String dob = p.dob() == null ? null : p.dob().toString();
        PassengerInput.Document document = p.document();
        NdcPassengerApi.TravelDocument travelDocument = new NdcPassengerApi.TravelDocument(name, p.nationality(),
                document == null || document.expirationDate() == null ? null : document.expirationDate().toString(),
                p.dob() == null ? null : p.dob().plusDays(1).toString(),
                document == null ? null : document.id(),
                document == null || document.type() == null ? null : DOCUMENT_TYPES.getOrDefault(document.type(), "None"),
                gender, p.nationality(), dob, p.nationality());
        return new NdcPassengerApi.BookPassenger(titleName, name, dob, gender,
                p.passengerType() == null ? "None" : PASSENGER_TYPES.getOrDefault(p.passengerType(), "None"),
                refId, travelDocument, parentName, p.nationality(), p.nationality(), null, null);
    }

    /**
     * Legacy {@code ContactTypeMapper}: the dialing code as {@code String.valueOf} (so a missing one is "null", as
     * legacy sent it), the number trimmed, the placeholder address.
     */
    private static NdcPassengerApi.Contact contact(PassengerInput p) {
        NdcPassengerApi.Phone phone = new NdcPassengerApi.Phone(PHONE_TYPE, String.valueOf(p.phoneCode()),
                trim(p.phoneNumber()));
        return new NdcPassengerApi.Contact(trim(p.email()), phone, PLACEHOLDER_ADDRESS);
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
