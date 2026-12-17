package com.odeysys.common.flight.client.ndc;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.flight.client.FareCheckConnector.ExtraKey;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON and mapping of the fare check (legacy v2 {@code FareCheckRequestDto / FareCheckResponseDto}). */
final class NdcFareCheck {

    private NdcFareCheck() {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Request(String supplier, String credentialsSelector, String responseId, String selectedOfferId,
                   Map<String, Services> passengersSelectedAncillaries, Map<String, Seats> passengersSelectedSeats) {
    }

    /** By segment id and by journey id. */
    record Services(Map<String, List<Service>> setSegmentsAncillaries, Map<String, List<Service>> setJourneysAncillaries) {
    }

    record Service(String additionalServiceCategory, String ancillaryCode, String quantity) {
    }

    record Seats(Map<String, Seat> setSegmentsSeats) {
    }

    record Seat(String cellCode, String cellId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(String responseId, String supplier, Map<String, NdcSearchApi.Journey> journeys,
                    Map<String, NdcSearchApi.Segment> flightSegments, Map<String, NdcSearchApi.PriceClass> priceClasses,
                    Map<String, NdcSearchApi.Baggage> baggageDetails, Offer selectedOffer,
                    Map<String, ConfirmedServices> passengersSelectedAncillaries,
                    Map<String, Map<String, ConfirmedSeat>> passengersSelectedSeats) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Offer(String offerId, List<String> offerJourneys, List<NdcSearchApi.PaxBreakdown> passengerFareBreakdown,
                 Price priceDetails, @JsonAlias("Refundability") String refundability) {
    }

    /** The total includes the selected services and seats. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Price(NdcSearchApi.Money totalAmount, NdcSearchApi.Money totalTaxAmount, NdcSearchApi.Money totalBaseAmount,
                 NdcSearchApi.Money totalAncillariesAmount, NdcSearchApi.Money totalSelectedSeatsAmount) {
    }

    /** "journyes" is the service's spelling. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ConfirmedServices(Map<String, List<ConfirmedService>> segmentsSelectedAncillaries,
                             @JsonAlias("journeysSelectedAncillaries")
                             Map<String, List<ConfirmedService>> journyesSelectedAncillaries) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ConfirmedService(String ancillaryCode, NdcSearchApi.Money price) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ConfirmedSeat(String cellCode, NdcSearchApi.Money price) {
    }

    static Request request(ConfirmedFlight flight, SelectedExtras extras) {
        String offerId = flight.currentOfferId() != null ? flight.currentOfferId() : flight.confirmedOfferId();
        return new Request(flight.offer().state().serviceSupplier(), flight.offer().state().market(),
                flight.currentResponseIdOrConfirmed(), offerId, services(extras), seats(extras));
    }

    /** Baggage and meals by the supplier's passenger key; every adult and child with a key has an entry (legacy). */
    static Map<String, Services> services(SelectedExtras extras) {
        Map<String, Services> services = new LinkedHashMap<>();
        for (SelectedExtras.PassengerExtras p : extras.passengers()) {
            if (p.type() == PaxType.INF || p.passengerRefId() == null || p.passengerRefId().isBlank()) {
                continue;
            }
            Services selected = new Services(new LinkedHashMap<>(), new LinkedHashMap<>());
            for (BaggageMeta bag : p.baggage()) {
                (Boolean.TRUE.equals(bag.isBaggagePerSegment()) ? selected.setSegmentsAncillaries()
                        : selected.setJourneysAncillaries()).computeIfAbsent(bag.flightId(), id -> new ArrayList<>())
                        .add(new Service(NdcAncillaryMapper.BAGGAGE, bag.ssrCode(), "1"));
            }
            for (MealMeta meal : p.meals()) {
                selected.setSegmentsAncillaries().computeIfAbsent(meal.flightId(), id -> new ArrayList<>())
                        .add(new Service(NdcAncillaryMapper.MEAL, meal.mealCode(), "1"));
            }
            services.put(p.passengerRefId(), selected);
        }
        return services;
    }

    static Map<String, Seats> seats(SelectedExtras extras) {
        Map<String, Seats> seats = new LinkedHashMap<>();
        for (SelectedExtras.PassengerExtras p : extras.passengers()) {
            if (p.seats().isEmpty() || p.passengerRefId() == null) {
                continue;
            }
            Map<String, Seat> bySegment = new LinkedHashMap<>();
            for (SelectedSeat seat : p.seats()) {
                bySegment.put(seat.segmentCode(), new Seat(seat.cellCode(), seat.cellId()));
            }
            seats.put(p.passengerRefId(), new Seats(bySegment));
        }
        return seats;
    }

    static NdcSearchApi.SearchResponse asSearchResponse(Response r) {
        return new NdcSearchApi.SearchResponse(r.responseId(), r.supplier(), r.journeys(), r.flightSegments(),
                r.priceClasses(), r.baggageDetails(), List.of(asOffer(r.selectedOffer())));
    }

    static NdcSearchApi.Offer asOffer(Offer o) {
        return new NdcSearchApi.Offer(o.offerId(), o.offerJourneys(), o.passengerFareBreakdown(),
                new NdcSearchApi.PriceDetails(o.priceDetails().totalAmount(), o.priceDetails().totalTaxAmount(),
                        o.priceDetails().totalBaseAmount()), o.refundability());
    }

    /**
     * The offer without its services and seats, which are charged on top of the fare; the supplier state of the stored
     * offer is kept (its search response id).
     */
    static FlightOffer withoutExtras(FlightOffer offer, Price price, double rate, FlightOffer stored) {
        BigDecimal extras = amount(price.totalAncillariesAmount()).add(amount(price.totalSelectedSeatsAmount()));
        BigDecimal converted = BigDecimal.valueOf(LegacyAmounts.round(extras.doubleValue() * rate));
        FlightOffer.Price p = offer.price();
        return new FlightOffer(offer.supplierName(), offer.supplierType(), offer.credentialId(),
                offer.refundableInfo(), offer.journeys(), offer.paxFares(), new FlightOffer.Price(p.base(), p.taxes(),
                p.total().subtract(converted), p.currency(), p.supplierTotal().subtract(extras), p.supplierCurrency(),
                p.rate()), offer.changeFee(), offer.cancelFee(), offer.multiCarrier(), offer.lcc(), stored.state(),
                null);
    }

    static Map<ExtraKey, Double> prices(Response response) {
        Map<ExtraKey, Double> prices = new HashMap<>();
        if (response.passengersSelectedAncillaries() != null) {
            response.passengersSelectedAncillaries().forEach((ref, selected) -> {
                if (selected != null) {
                    addServices(prices, ref, selected.segmentsSelectedAncillaries());
                    addServices(prices, ref, selected.journyesSelectedAncillaries());
                }
            });
        }
        if (response.passengersSelectedSeats() != null) {
            response.passengersSelectedSeats().forEach((ref, bySegment) -> {
                if (bySegment != null) {
                    bySegment.forEach((segment, seat) -> {
                        if (seat != null && seat.price() != null && seat.price().amount() != null) {
                            prices.put(new ExtraKey(ref, segment, seat.cellCode()),
                                    seat.price().amount().doubleValue());
                        }
                    });
                }
            });
        }
        return prices;
    }

    private static void addServices(Map<ExtraKey, Double> prices, String ref,
                                    Map<String, List<ConfirmedService>> byFlight) {
        if (byFlight == null) {
            return;
        }
        byFlight.forEach((flightId, services) -> {
            if (services != null) {
                services.stream().filter(s -> s != null && s.price() != null && s.price().amount() != null)
                        .forEach(s -> prices.put(new ExtraKey(ref, flightId, s.ancillaryCode()),
                                s.price().amount().doubleValue()));
            }
        });
    }

    private static BigDecimal amount(NdcSearchApi.Money money) {
        return money == null || money.amount() == null ? BigDecimal.ZERO : money.amount();
    }
}
