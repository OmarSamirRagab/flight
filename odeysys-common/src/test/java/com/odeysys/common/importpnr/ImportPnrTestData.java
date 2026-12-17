package com.odeysys.common.importpnr;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.common.importpnr.model.ImportedPnr;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** A return trip CAI-DXB of one adult, imported from a supplier that prices in USD. */
public final class ImportPnrTestData {

    public static final FlightSearchService.Searcher SEARCHER =
            new FlightSearchService.Searcher(11, 12, "AGN1", 7, "EGP", "corr", "67", 1, 2);

    private ImportPnrTestData() {
    }

    public static ImportedPnr.Passenger john() {
        return new ImportedPnr.Passenger(PaxType.ADT, "MR", "JOHN", "DOE", false, LocalDate.of(1990, 1, 1), 36, true,
                null, null, "0100", "A123", LocalDate.of(2030, 1, 1), "EG");
    }

    public static ImportedPnr pnr(boolean ticketed, ImportedPnr.Passenger... passengers) {
        return new ImportedPnr("ABC123", "MSLOC", "66DQ", "UR1", "AR1", ticketed, List.of(passengers), List.of(
                new ImportedPnr.Journey("CAI", "DXB", LocalDate.of(2027, 1, 10), "Economy"),
                new ImportedPnr.Journey("DXB", "CAI", LocalDate.of(2027, 1, 20), "Economy")), "{\"own\":1}");
    }

    public static FlightOffer offer(String total) {
        BigDecimal amount = new BigDecimal(total);
        BigDecimal taxes = new BigDecimal("1000");
        return new FlightOffer("Galileo", null, 42, "Gal",
                List.of(journey("CAI", "DXB", 10), journey("DXB", "CAI", 20)),
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 1, amount.subtract(taxes), taxes)),
                new FlightOffer.Price(amount.subtract(taxes), taxes, amount, "EGP",
                        amount.divide(new BigDecimal("50")), "USD", new BigDecimal("50")),
                null, null, false, false, null, null);
    }

    private static FlightOffer.Journey journey(String from, String to, int day) {
        LocalDateTime departure = LocalDateTime.of(2027, 1, day, 8, 0);
        return new FlightOffer.Journey(from, to, 0, "Economy", "MS", List.of(new FlightOffer.Segment(from, to,
                departure, departure.plusHours(4), "", "", 240, "MS", "910", "MS", null, "738",
                new FlightOffer.SegmentFare("Economy", "K", "K"))),
                new FlightOffer.JourneyFare("Classic", "Published Fare", null,
                        List.of(new FlightOffer.Baggage(PaxType.ADT, "1P", null))));
    }
}
