package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.client.AncillaryConnector.SeatCell;
import com.odeysys.common.flight.client.AncillaryConnector.SeatDeck;
import com.odeysys.common.flight.client.AncillaryConnector.SeatMap;
import com.odeysys.common.flight.client.AncillaryConnector.SeatPassenger;
import com.odeysys.common.flight.client.AncillaryConnector.SeatRow;
import com.odeysys.common.flight.client.AncillaryConnector.SeatSegment;
import com.odeysys.common.flight.client.AncillaryConnector.SeatZone;
import com.odeysys.common.flight.client.AncillaryConnector.SelectedBundle;
import com.odeysys.common.flight.dto.SeatMapResponse;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.SeatMapRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Seat map of a confirmed flight with each passenger's price per seat (port of legacy {@code SeatMapServiceImpl},
 * {@code SeatMapSupplierResponseMapper} and {@code SeatMapApiResponseMapper}). The supplier's new offer identity is kept
 * with the flight for the next step.
 */
@Service
@RequiredArgsConstructor
public class SeatMapService {

    static final String MSG_FAILED = "Unable to load the seat map for this flight. Please try again.";
    static final String PAID = "AvailablePaid";
    private static final Map<String, String> CABIN_CLASSES = Map.of("ECONOMY", "ECONOMY", "BUSINESS", "BUSINESS",
            "FIRST CLASS", "FIRST_CLASS", "PREMIUM ECONOMY", "PREMIUM_ECONOMY");

    private final AddPaxService addPaxService;
    private final AncillaryCaller caller;
    private final SeatMapRuleRepository rules;
    private final FlightTokenStore tokenStore;
    private final QuoteSigner signer;

    /** @param extras the chosen bundles decide which seats are sold; other extras are not sent */
    public SeatMapResponse seatMap(FlightSearchService.Searcher searcher, String token, ConfirmedFlight flight,
                                   List<PassengerInput> passengers, SelectedExtras extras) {
        addPaxService.checkTravelDocuments(flight.query(), passengers);
        SeatMap map = caller.call(searcher, flight, selectedBundles(extras), LegacyApiException::badRequest, MSG_FAILED,
                AncillaryConnector::seatMap);
        List<String> seatMapRules = rules.find(caller.account(searcher, flight).supplierId());
        if (!tokenStore.update(token, flight.withNewerIdentity(map.offerId(), map.responseId()),
                searcher.agencyCode(), searcher.userId())) {
            throw ConfirmedFlightLoader.gone();
        }

        Map<String, SeatPassenger> seated = new LinkedHashMap<>();
        List<SeatMapResponse.Passenger> passengerList = new ArrayList<>();
        for (PassengerInput passenger : passengers) {
            String key = supplierKey(passenger, map.passengers());
            int type = passenger.passengerType() == null || passenger.passengerType() < 1
                    || passenger.passengerType() > 3 ? -1 : passenger.passengerType() - 1;
            passengerList.add(new SeatMapResponse.Passenger(key == null ? "-1" : key, type,
                    new SeatMapResponse.Name(passenger.firstName(), passenger.lastName())));
            if (key != null && type != 2) {
                seated.put(key, map.passengers().get(key));
            }
        }
        long expiresAt = signer.expiresAt();
        String scope = QuoteSigner.scope(token, searcher.agencyCurrency());
        return new SeatMapResponse(searcher.agencyCurrency(), passengerList,
                map.segments().stream().map(segment -> segment(scope, segment, seated, expiresAt)).toList(),
                map.offerId(), map.responseId(), seatMapRules);
    }

    static List<SelectedBundle> selectedBundles(SelectedExtras extras) {
        return extras.bundles().stream().map(b -> new SelectedBundle(b.flightId(), b.bundleCode())).toList();
    }

    /**
     * The supplier's passenger keys have no agreed meaning: a passenger is recognised by the travel document the
     * supplier echoes, the only value both sides have. Without one nobody is guessed, as legacy.
     */
    private static String supplierKey(PassengerInput passenger, Map<String, SeatPassenger> supplierPassengers) {
        String document = passenger.document() == null ? null : passenger.document().id();
        if (document == null || document.isEmpty()) {
            return null;
        }
        return supplierPassengers.entrySet().stream()
                .filter(entry -> document.equals(entry.getValue().documentNumber()))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /** Legacy quirk kept: the marketing carrier and flight number repeat the operating ones. */
    private SeatMapResponse.Segment segment(String scope, SeatSegment s, Map<String, SeatPassenger> passengers,
                                            long expiresAt) {
        List<SeatMapResponse.Deck> decks = s.decks().stream().map(deck -> new SeatMapResponse.Deck(deckName(deck),
                deck.zones().stream().map(zone -> zone(scope, s.segmentId(), zone, passengers, expiresAt)).toList()))
                .toList();
        return new SeatMapResponse.Segment(s.segmentId(), s.origin(), s.destination(),
                s.departure() == null ? "" : s.departure(), s.arrival() == null ? "" : s.arrival(),
                s.departureTerminal(), s.arrivalTerminal(), s.flightTime(), s.carrier(), s.flightNumber(), s.carrier(),
                s.flightNumber(), s.equipment(), new SeatMapResponse.CabinLayout(decks));
    }

    /** Legacy {@code DeckType.mapDeckType}: the lower deck is shown as the main one. */
    private static String deckName(SeatDeck deck) {
        if (deck.name() == null || deck.name().isEmpty()) {
            return null;
        }
        return switch (deck.name().toUpperCase()) {
            case "MAIN", "LOWER" -> "MAIN";
            case "UPPER" -> "UPPER";
            default -> "UNKNOWN";
        };
    }

    private SeatMapResponse.Zone zone(String scope, String segmentId, SeatZone zone,
                                      Map<String, SeatPassenger> passengers, long expiresAt) {
        List<SeatMapResponse.Column> columns = new ArrayList<>();
        for (String label : zone.columns()) {
            boolean seat = label != null && !label.isEmpty();
            columns.add(new SeatMapResponse.Column(columns.size(), seat ? label : "AISLE", seat ? "SEAT" : "AISLE"));
        }
        List<SeatMapResponse.Row> rows = zone.rows().stream()
                .map(row -> row(scope, segmentId, row, zone.columns(), passengers, expiresAt)).toList();
        // Legacy failed on a cabin name it did not know; it is shown as the supplier wrote it.
        String cabinClass = zone.cabinClass() == null ? null
                : CABIN_CLASSES.getOrDefault(zone.cabinClass(), zone.cabinClass());
        return new SeatMapResponse.Zone(zone.zoneId(), rows.size(), columns.size(), cabinClass, columns, rows);
    }

    /** One cell per column; an aisle, lavatory or missing seat is an {@code Aisle} cell, as legacy. */
    private SeatMapResponse.Row row(String scope, String segmentId, SeatRow row, List<String> columns,
                                    Map<String, SeatPassenger> passengers, long expiresAt) {
        List<SeatMapResponse.Cell> cells = new ArrayList<>();
        for (String column : columns) {
            SeatCell cell = column == null || column.isEmpty() ? null : row.seats().get(column);
            cells.add(cell == null
                    ? new SeatMapResponse.Cell("Aisle", null, null, null, null, null, List.of())
                    : new SeatMapResponse.Cell("Seat", cell.cellId(), cell.code(), column, cell.availability(),
                    cell.characteristics(), passengers.entrySet().stream().map(passenger -> offer(scope, segmentId,
                    cell, passenger.getKey(), passenger.getValue(), expiresAt)).toList()));
        }
        return new SeatMapResponse.Row(row.number(), cells);
    }

    /** A paid seat the supplier gave no price for is not offered (legacy offered it for 0). */
    private SeatMapResponse.SeatOffer offer(String scope, String segmentId, SeatCell cell, String passengerKey,
                                            SeatPassenger passenger, long expiresAt) {
        Double price = cell.prices().getOrDefault(passengerKey, cell.flatPrice());
        boolean eligible = passenger.seatsBySegment().getOrDefault(segmentId, Set.of()).contains(cell.code())
                && (price != null || !PAID.equals(cell.availability()));
        double shown = eligible && price != null ? price : 0;
        return new SeatMapResponse.SeatOffer(passengerKey, eligible, shown, QuoteSignatures.signSeat(signer, scope,
                eligible, segmentId, cell.cellId(), cell.code(), shown, expiresAt), expiresAt);
    }
}
