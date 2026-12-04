package com.odeysys.portal.booking.service;

import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.service.AddPaxService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.AddPaxRequest;
import com.odeysys.portal.booking.dto.AddPaxResponse;
import com.odeysys.portal.booking.dto.PassengerData;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** {@code POST /v2/booking/add-pax}: port of legacy {@code PaxServiceImpl.preGetAddPaxResponse}. */
@Service
@RequiredArgsConstructor
public class AddPaxPortalService {

    /** Legacy {@code Constants.PASSENGER_LIST_CANNOT_BE_NULL} ({@code @NotNull} on the request). */
    static final String MSG_PASSENGERS_REQUIRED = "Passenger List Cannot Be Null";
    static final String MSG_INVALID_DATE = "Must be a date (yyyy-MM-dd).";

    private final PassengerDetailsPortalService passengerDetails;
    private final AddPaxService addPaxService;

    public AddPaxResponse addPax(PortalSessionUser user, String flightToken, AddPaxRequest request) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        if (request == null || request.passengers() == null) {
            throw passengersRequired();
        }
        AddPaxService.Outcome outcome = addPaxService.addPassengers(FlightSearchPortalService.searcher(user),
                flightToken.trim(), flight, toInputs(request.passengers()));
        return new AddPaxResponse(outcome.addPassengerDetailsOfferId(), outcome.responseId());
    }

    /** Legacy {@code @NotNull} on the passenger list: 400 {@code ApiError}. */
    static BadRequestException passengersRequired() {
        return (BadRequestException) new BadRequestException(MSG_PASSENGERS_REQUIRED)
                .addDetails(List.of(ErrorDetail.of("passengers", "NotNull", MSG_PASSENGERS_REQUIRED)));
    }

    /** Dates are checked here; legacy Jackson refused a malformed date with 400. */
    static List<PassengerInput> toInputs(List<PassengerData> passengers) {
        List<PassengerInput> inputs = new ArrayList<>();
        List<ErrorDetail> errors = new ArrayList<>();
        for (int i = 0; i < passengers.size(); i++) {
            PassengerData p = passengers.get(i);
            if (p == null) {
                inputs.add(null);
                continue;
            }
            LocalDate dob = date(p.dob(), "passengers[" + i + "].dob", errors);
            PassengerInput.Document document = p.document() == null ? null : new PassengerInput.Document(
                    p.document().type(), p.document().id(),
                    date(p.document().expirationDate(), "passengers[" + i + "].document.expirationDate", errors));
            inputs.add(new PassengerInput(p.sequence(), p.passengerType(), p.title(), p.assignedTo(),
                    p.name() == null ? null : p.name().firstName(), p.name() == null ? null : p.name().lastName(),
                    dob, p.email(), p.phone() == null ? null : p.phone().code(),
                    p.phone() == null ? null : phoneNumber(p.phone().number()), document, p.nationality()));
        }
        if (!errors.isEmpty()) {
            throw (BadRequestException) new BadRequestException("Invalid request").addDetails(errors);
        }
        return inputs.stream().filter(java.util.Objects::nonNull).toList();
    }

    /** Legacy kept the number as a {@code long}: leading zeros and spaces were lost. */
    static String phoneNumber(String number) {
        if (number == null || number.isBlank()) {
            return number;
        }
        try {
            return String.valueOf(Long.parseLong(number.trim()));
        } catch (NumberFormatException e) {
            return number.trim();
        }
    }

    private static LocalDate date(String value, String field, List<ErrorDetail> errors) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            errors.add(ErrorDetail.of(field, "INVALID_DATE", MSG_INVALID_DATE));
            return null;
        }
    }
}
