package com.odeysys.common.importpnr.service;

import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.HoldBookingRowsBuilder;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The rows of an imported booking: those of any booking ({@link HoldBookingRowsBuilder}) with what legacy
 * {@code FlightBookingHelper} wrote differently for {@code isImportPnr}.
 */
final class ImportPnrRows {

    private ImportPnrRows() {
    }

    /** @param customerCountryId {@code TT_COUNTRY.COUNTRY_ID} of the first passenger's nationality, or null */
    record Input(ImportPnrSession session, BookingAgent agent, String orderId, String bookingRef, boolean sendEmail,
                 BigDecimal usdRate, BigDecimal agencyToSupplierRoe, String customerCountryId, LocalDateTime now) {
    }

    static HoldBookingRows build(Input in) {
        ImportedPnr pnr = in.session().pnr();
        ConfirmedFlight flight = in.session().flight();
        HoldBookingRows rows = rows(in, flight);

        rows.book().put("IMPORT_PNR_CASE", 1);
        rows.book().put("MANUAL_IMPORT_PRICING", 0);
        for (Map<String, Object> segment : rows.segments()) {
            segment.put("SP_PNR", pnr.supplierPnr());
            segment.put("AIRLINE_PNR", pnr.airlinePnr());
            segment.put("UNIVERSAL_RECORD_LOCATOR", pnr.recordLocator());
            segment.put("RESERVATION_RECORD_LOCATOR", pnr.reservationLocator());
        }
        for (int i = 0; i < rows.passengers().size(); i++) {
            ImportedPnr.Passenger passenger = pnr.passengers().get(i);
            Map<String, Object> row = rows.passengers().get(i);
            row.put("LEAD_PASSENGER", passenger.lead() ? 1 : 0);
            if (passenger.birthDate() == null) {
                row.put("AGE", passenger.age());
            }
            if (passenger.female() != null) {
                row.put("GENDER", passenger.female() ? 1 : 0);
            }
        }
        rows.invoice().put("TICKETING_PCC_ID", flight.offer().credentialId());
        if (ImportPnrService.ruleTripType(pnr) != TripType.ROUND_TRIP) {
            return rows;
        }
        // The duplicate guard must know a return trip by the same hash as when it is booked here.
        ConfirmedFlight roundTrip = new ConfirmedFlight(flight.userId(), flight.agencyCode(), TripType.ROUND_TRIP,
                flight.fareMismatch(), flight.bookingCycleId(), flight.agentMarkup(), flight.query(), flight.offer(),
                null, null, flight.flags(), false, flight.createdAt());
        return new HoldBookingRows(rows.orderId(), rows.bookingRef(), rows.order(), rows.productRef(),
                rows.customer(), rows.book(), rows.segments(), rows.passengers(), rows.paxSegments(), rows.legs(),
                rows.invoice(), rows.taxBreakup(), rows.passengerTravellers(), rows(in, roundTrip).tripHashes(),
                rows.journeys(), rows.passengerKeys(), rows.extras(), rows.extrasTotal());
    }

    private static HoldBookingRows rows(Input in, ConfirmedFlight flight) {
        return HoldBookingRowsBuilder.build(new HoldBookingRowsBuilder.Input(flight,
                passengers(in.session().pnr(), in.agent().email()), null, in.agent(), in.orderId(), in.bookingRef(),
                in.sendEmail(), in.usdRate(), in.agencyToSupplierRoe(), in.customerCountryId(), in.now(),
                SelectedExtras.NONE));
    }

    /** @param agentEmail for passengers whose PNR has no e-mail: legacy wrote a placeholder into the PNR */
    static List<PassengerInput> passengers(ImportedPnr pnr, String agentEmail) {
        List<PassengerInput> inputs = new ArrayList<>();
        for (ImportedPnr.Passenger p : pnr.passengers()) {
            inputs.add(new PassengerInput(inputs.size() + 1, p.type().ordinal() + 1, title(p.title()), p.assignedTo(),
                    p.firstName(), p.lastName(), p.birthDate(), p.email() == null ? agentEmail : p.email(), null,
                    p.phone(), p.passportNumber() == null ? null
                    : new PassengerInput.Document(1, p.passportNumber(), p.passportExpiry()), p.nationality()));
        }
        return inputs;
    }

    /** Legacy {@code TypeTitle}; null for any other title. */
    private static Integer title(String title) {
        return switch (title == null ? "" : title.trim().toUpperCase(Locale.ROOT)) {
            case "MR" -> 0;
            case "MS" -> 1;
            case "MRS" -> 2;
            case "MISS" -> 3;
            case "MSTR" -> 4;
            case "INFANT" -> 5;
            default -> null;
        };
    }
}
