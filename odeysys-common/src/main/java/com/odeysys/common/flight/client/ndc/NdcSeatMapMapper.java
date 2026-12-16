package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.AncillaryConnector.SeatCell;
import com.odeysys.common.flight.client.AncillaryConnector.SeatDeck;
import com.odeysys.common.flight.client.AncillaryConnector.SeatMap;
import com.odeysys.common.flight.client.AncillaryConnector.SeatPassenger;
import com.odeysys.common.flight.client.AncillaryConnector.SeatRow;
import com.odeysys.common.flight.client.AncillaryConnector.SeatSegment;
import com.odeysys.common.flight.client.AncillaryConnector.SeatZone;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Seat map answer of the NDC integration service (port of legacy {@code SeatMapSupplierResponseMapper}). */
final class NdcSeatMapMapper {

    private static final String SEAT = "Seat";
    /** These have no price (legacy). */
    private static final Set<String> NOT_FOR_SALE = Set.of("Occupied", "Blocked");
    private static final Set<String> AVAILABILITIES = Set.of("AvailableFree", "AvailablePaid", "Occupied", "Blocked",
            "AvailableAferReservation");

    private NdcSeatMapMapper() {
    }

    /** The currency of the first priced seat; empty when no seat has a price. */
    static Optional<String> currency(NdcAncillaryApi.SeatMapResponse response) {
        return each(response.seatMapDetails()).flatMap(details -> each(details.rows()))
                .flatMap(row -> each(row.cells())).filter(NdcSeatMapMapper::isSeat)
                .map(NdcAncillaryApi.SeatCell::cellDetails)
                .flatMap(cell -> Stream.concat(each(cell.seatPriceDetailsByPassenger()),
                        Stream.ofNullable(cell.seatPriceDetails())))
                .map(NdcAncillaryApi.SeatPrice::totalPrice).filter(Objects::nonNull)
                .map(NdcSearchApi.Money::currency).filter(c -> c != null && !c.isBlank()).findFirst();
    }

    static SeatMap map(NdcAncillaryApi.SeatMapResponse response, double rate) {
        Map<String, SeatPassenger> passengers = new LinkedHashMap<>();
        if (response.passengersDetails() != null) {
            response.passengersDetails().forEach((key, passenger) -> {
                if (passenger != null) {
                    passengers.put(key, new SeatPassenger(passenger.documentNumber(), seatsBySegment(passenger)));
                }
            });
        }
        List<SeatSegment> segments = new ArrayList<>();
        if (response.flightSegments() != null) {
            response.flightSegments().forEach((id, s) -> segments.add(new SeatSegment(id, s.origin(), s.destination(),
                    s.departureDateTime(), s.arrivalDateTime(), s.departureTerminal(), s.arrivalTerminal(),
                    s.flightTime(), s.operatingCarrierCode(),
                    empty(s.operatingFlightNumber()) ? s.marketingFlightNumber() : s.operatingFlightNumber(),
                    s.equipment(), decks(response.seatMapDetails() == null ? null
                    : response.seatMapDetails().get(id), rate))));
        }
        return new SeatMap(response.offerId(), response.responseId(), passengers, segments);
    }

    /** The seats of all decks together (legacy kept only the last deck's). */
    private static Map<String, Set<String>> seatsBySegment(NdcAncillaryApi.SeatPassenger passenger) {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        if (passenger.passengersSeatMapAvailability() != null) {
            passenger.passengersSeatMapAvailability().forEach((segment, decks) -> {
                Set<String> seats = new HashSet<>();
                each(decks).forEach(seats::addAll);
                result.put(segment, seats);
            });
        }
        return result;
    }

    private static List<SeatDeck> decks(NdcAncillaryApi.SeatDetails details, double rate) {
        if (details == null || details.cabinLayoutsByDeck() == null) {
            return List.of();
        }
        List<SeatDeck> decks = new ArrayList<>();
        details.cabinLayoutsByDeck().forEach((name, layout) -> decks.add(new SeatDeck(name, layout == null ? List.of()
                : each(layout.zones()).map(zone -> new SeatZone(zone.zoneId(), zone.cabinClass(),
                zone.columns() == null ? List.of() : zone.columns(), rows(details, name, zone.zoneId(), rate)))
                .toList())));
        return decks;
    }

    private static List<SeatRow> rows(NdcAncillaryApi.SeatDetails details, String deck, String zoneId, double rate) {
        Map<Integer, Map<String, SeatCell>> byNumber = new TreeMap<>();
        each(details.rows()).filter(row -> row.rowNumber() != null && Objects.equals(row.deck(), deck)
                && Objects.equals(row.zoneId(), zoneId)).forEach(row -> {
            Map<String, SeatCell> seats = byNumber.computeIfAbsent(row.rowNumber(), n -> new LinkedHashMap<>());
            each(row.cells()).filter(cell -> isSeat(cell) && cell.column() != null)
                    .forEach(cell -> seats.putIfAbsent(cell.column(), seat(cell.cellDetails(), rate)));
        });
        return byNumber.entrySet().stream().map(entry -> new SeatRow(entry.getKey(), entry.getValue())).toList();
    }

    private static SeatCell seat(NdcAncillaryApi.CellDetails cell, double rate) {
        Map<String, Double> prices = new LinkedHashMap<>();
        Double flat = null;
        if (!NOT_FOR_SALE.contains(String.valueOf(cell.cellAvailability()))) {
            if (cell.seatPriceDetailsByPassenger() != null) {
                cell.seatPriceDetailsByPassenger().forEach((passenger, price) -> {
                    Double amount = amount(price, rate);
                    if (amount != null) {
                        prices.put(passenger, amount);
                    }
                });
            }
            flat = amount(cell.seatPriceDetails(), rate);
        }
        return new SeatCell(cell.cellID(), cell.cellCode(), cell.cellAvailability() != null
                && AVAILABILITIES.contains(cell.cellAvailability()) ? cell.cellAvailability() : null,
                each(cell.cellCharacteristics()).map(c -> empty(c.description()) ? c.padisCode() : c.description())
                        .filter(Objects::nonNull).toList(), prices, flat);
    }

    private static Double amount(NdcAncillaryApi.SeatPrice price, double rate) {
        return price == null || price.totalPrice() == null || price.totalPrice().amount() == null ? null
                : LegacyAmounts.round(price.totalPrice().amount().doubleValue() * rate);
    }

    private static boolean isSeat(NdcAncillaryApi.SeatCell cell) {
        return SEAT.equals(cell.cellCategory()) && cell.cellDetails() != null;
    }

    private static boolean empty(String value) {
        return value == null || value.isEmpty();
    }

    private static <T> Stream<T> each(Collection<T> items) {
        return items == null ? Stream.empty() : items.stream().filter(Objects::nonNull);
    }

    private static <T> Stream<T> each(Map<?, T> items) {
        return items == null ? Stream.empty() : each(items.values());
    }
}
