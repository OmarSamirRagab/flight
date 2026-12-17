package com.odeysys.common.importpnr.model;

import com.odeysys.common.flight.model.PaxType;

import java.time.LocalDate;
import java.util.List;

/**
 * A PNR as the supplier holds it, read by an {@link com.odeysys.common.connector.ImportPnrConnector}. Holds passenger
 * documents: never log it.
 *
 * @param supplierPnr        the supplier's record locator of the booking (legacy {@code serviceProviderPNR})
 * @param officeId           office that created the PNR (legacy {@code pnrGeneratedOfficeId}), may be null
 * @param recordLocator      {@code TT_TS_FB_SEGMENT_DETAIL.UNIVERSAL_RECORD_LOCATOR}, null when the supplier has none
 * @param reservationLocator {@code RESERVATION_RECORD_LOCATOR}, null when the supplier has none
 * @param ticketed           the supplier already issued tickets for it
 * @param passengers         in the supplier's order; a ticket names its passenger by the position in this list
 * @param state              the connector's own data, opaque to everyone else
 */
public record ImportedPnr(String supplierPnr, String airlinePnr, String officeId, String recordLocator,
                          String reservationLocator, boolean ticketed, List<Passenger> passengers,
                          List<Journey> journeys, String state) {

    public ImportedPnr {
        passengers = List.copyOf(passengers);
        journeys = List.copyOf(journeys);
    }

    public int count(PaxType type) {
        return (int) passengers.stream().filter(p -> p.type() == type).count();
    }

    /**
     * @param title      as the supplier wrote it ("MR"), may be blank
     * @param female     null when the supplier does not say
     * @param age        0 when unknown
     * @param assignedTo an infant's adult, by its position (from 1) in the passenger list; null otherwise
     */
    public record Passenger(PaxType type, String title, String firstName, String lastName, Boolean female,
                            LocalDate birthDate, int age, boolean lead, Integer assignedTo, String email, String phone,
                            String passportNumber, LocalDate passportExpiry, String nationality) {

        /** Without the personal data. */
        @Override
        public String toString() {
            return "Passenger[" + type + "]";
        }
    }

    /** One journey of the itinerary: first origin, last destination, departure date. */
    public record Journey(String origin, String destination, LocalDate date, String cabinClass) {
    }

    @Override
    public String toString() {
        return "ImportedPnr[" + supplierPnr + ", " + journeys + "]";
    }
}
