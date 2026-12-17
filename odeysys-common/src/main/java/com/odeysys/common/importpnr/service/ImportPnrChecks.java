package com.odeysys.common.importpnr.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.repository.ImportPnrRepository;
import com.odeysys.common.importpnr.repository.ImportPnrRepository.BookedPnr;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Whether this agency may import a PNR: what this system knows about it, and what the PNR itself must have. */
@Service
@RequiredArgsConstructor
public class ImportPnrChecks {

    public static final String MSG_ALREADY_EXISTS =
            "This PNR is already exist kindly go to My Booking section to retrieve the details.";
    static final String MSG_BOOKED_BY_AGENCY = "One segment of this order is already booked by %s (%s) and %s , please "
            + "select the same details to book this segment.";
    static final String MSG_BOOKED_BY_BRANCH = "One segment of this order is already booked by %s (%s) , please select "
            + "the same details to book this segment.";
    static final String MSG_NO_SEGMENTS = "No Segments found for this PNR.";
    static final String MSG_SSR = "SSR is needed for the provided PNR: %s";
    static final String MSG_HOLD_PCC = "The requested PNR cannot be imported. Please refer to Customer Service.";
    static final String ENABLE_HOLD_PCC_VALIDATION = "ENABLE_HOLD_PCC_VALIDATION";

    /** {@code BookingStatus} CANCELLED, VOIDED, REFUNDED: the PNR may be imported again. */
    private static final Set<Integer> ENDED = Set.of(8, 12, 13);
    /** An import whose payment was not completed or failed: it may be tried again. */
    private static final Set<Integer> NOT_TICKETED = Set.of(0, 4);

    private final ImportPnrRepository repository;
    private final BookingDetailsRepository organizations;
    private final UserRepository users;
    private final SystemSettingService settings;
    private final PassengerStepRepository airports;

    /** The PNR is not booked here, or only by this agency and no longer (or not yet) ticketed. */
    public void checkNotBooked(String pnr, String agencyCode, String branchCode) {
        List<BookedPnr> bookings = repository.bookings(pnr);
        if (bookings.stream().anyMatch(b -> !ENDED.contains(b.bookingStatus())
                && !(b.imported() && NOT_TICKETED.contains(b.bookingStatus())))) {
            throw LegacyApiException.conflict(MSG_ALREADY_EXISTS);
        }
        for (BookedPnr booking : bookings) {
            if (booking.branchCode() == null) {
                continue;
            }
            if (booking.agencyCode() == null) {
                throw LegacyApiException.conflict(MSG_BOOKED_BY_BRANCH.formatted(
                        organization(booking.branchCode()), booking.branchCode()));
            }
            if (!booking.agencyCode().equalsIgnoreCase(agencyCode) || !booking.branchCode().equalsIgnoreCase(branchCode)) {
                throw LegacyApiException.conflict(MSG_BOOKED_BY_AGENCY.formatted(organization(booking.agencyCode()),
                        booking.agencyCode(), users.findById(booking.createdBy()).map(User::getFirstName).orElse("")));
            }
        }
    }

    private String organization(String code) {
        return organizations.organizationName(code).orElse("");
    }

    /** It has flights, passports for a trip between countries (legacy {@code validateSSR}), and an allowed office. */
    public void checkImportable(ImportedPnr pnr, int credentialId) {
        if (pnr.journeys().isEmpty()) {
            throw LegacyApiException.conflict(MSG_NO_SEGMENTS);
        }
        if (isInternational(pnr) && pnr.passengers().stream().anyMatch(p -> p.passportNumber() == null
                || p.passportNumber().isBlank())) {
            throw LegacyApiException.conflict(MSG_SSR.formatted(pnr.supplierPnr()));
        }
        checkOffice(pnr, credentialId);
    }

    public void checkOffice(ImportedPnr pnr, int credentialId) {
        if (settings.isActionEnabled(ENABLE_HOLD_PCC_VALIDATION)
                && !repository.isOfficeAllowed(credentialId, pnr.officeId())) {
            throw LegacyApiException.conflict(MSG_HOLD_PCC);
        }
    }

    private boolean isInternational(ImportedPnr pnr) {
        Set<String> codes = new HashSet<>();
        pnr.journeys().forEach(j -> {
            codes.add(j.origin());
            codes.add(j.destination());
        });
        Map<String, AirportCountry> countries = airports.airportCountries(codes);
        return countries.values().stream().map(AirportCountry::countryId).distinct().count() > 1;
    }
}
