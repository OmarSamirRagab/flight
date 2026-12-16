package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PassengerValidatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final Map<String, AirportCountry> COUNTRIES = Map.of("CAI", new AirportCountry(67, "EG"),
            "JED", new AirportCountry(1, "SA"));

    static PassengerInput adult(int seq, String first, String last, PassengerInput.Document doc) {
        return new PassengerInput(seq, 1, 0, null, first, last, LocalDate.of(1990, 1, 1), "a@b.com", "20", "100",
                doc, "EG");
    }

    static PassengerInput.Document passport(String id) {
        return new PassengerInput.Document(1, id, LocalDate.of(2030, 1, 1));
    }

    private static ConfirmedFlight flight(String supplier) {
        return PaxTestFlights.oneWay(supplier, ConfirmedOfferFlags.NONE);
    }

    private static Map<String, String> errors(ConfirmedFlight flight, List<PassengerInput> pax) {
        return PassengerValidator.errors(flight, pax, true, COUNTRIES, TODAY);
    }

    @Test
    void validPassengerPasses() {
        assertThat(errors(flight("Svc"), List.of(adult(1, "Omar", "Samir", passport("A1234567"))))).isEmpty();
    }

    @Test
    void missingNameFailsClosedInsteadOfBeingSkipped() {
        assertThat(errors(flight("Svc"), List.of(adult(1, null, "Samir", passport("A1")))))
                .containsEntry("fname_0", "name cannot be null");
    }

    @Test
    void nameRulesUseLegacyMessages() {
        Map<String, String> errors = errors(flight("FlyNas"), List.of(adult(1, "Om", "Sa  mir ", passport("A1"))));
        assertThat(errors).containsEntry("fname_0", "Name too short").containsEntry("lname_0", "Only single spaces allowed");
    }

    @Test
    void titleMustMatchGender() {
        PassengerInput miss = new PassengerInput(1, 1, 3, null, "Omar", "Samir", LocalDate.of(1990, 1, 1), "a@b.com",
                null, null, passport("A1"), "EG");
        assertThat(errors(flight("Svc"), List.of(miss))).containsEntry("Title_0",
                "Inappropriate title for the specified gender");
    }

    @Test
    void ageIsCheckedPerTypeAgainstTheTravelDate() {
        PassengerInput child = new PassengerInput(1, 2, 0, null, "Omar", "Samir", LocalDate.of(2000, 1, 1), "a@b.com",
                null, null, passport("A1"), "EG");
        assertThat(errors(flight("Svc"), List.of(child))).containsEntry("age_0",
                "Child shouldn't be greater than 12 or less than 2 based on Svc rules");
    }

    @Test
    void missingDobIsAnError() {
        PassengerInput p = new PassengerInput(1, 1, 0, null, "Omar", "Samir", null, "a@b.com", null, null,
                passport("A1"), "EG");
        assertThat(errors(flight("Svc"), List.of(p))).containsEntry("age_0", "Empty Date Input Please Fill it");
    }

    @Test
    void infantMustHaveItsOwnAdult() {
        PassengerInput a = adult(1, "Omar", "Samir", passport("A1"));
        PassengerInput i1 = new PassengerInput(2, 3, 0, 1, "Baby", "One", LocalDate.of(2026, 6, 1), "a@b.com", null,
                null, passport("A2"), "EG");
        PassengerInput i2 = new PassengerInput(3, 3, 0, 1, "Baby", "Two", LocalDate.of(2026, 6, 1), "a@b.com", null,
                null, passport("A3"), "EG");
        Map<String, String> errors = errors(flight("Svc"), List.of(a, i1, i2));
        assertThat(errors).doesNotContainKey("assignedTo_1").containsEntry("assignedTo_2",
                "Infant must be assigned to an existing adult from the passengers");
    }

    @Test
    void documentFormats() {
        PassengerInput iqama = adult(1, "Omar", "Samir", new PassengerInput.Document(2, "1234", LocalDate.of(2030, 1, 1)));
        PassengerInput nid = adult(2, "Ali", "Samir", new PassengerInput.Document(3, null, LocalDate.of(2030, 1, 1)));
        Map<String, String> errors = errors(flight("Svc"), List.of(iqama, nid));
        assertThat(errors).containsKeys("IQAMA_0", "NATIONAL-ID_1");
    }

    @Test
    void airCairoEgyptianPassportRule() {
        assertThat(errors(flight("AirSMCairo"), List.of(adult(1, "Omar", "Samir", passport("12345678")))))
                .containsEntry("passport_0", PassengerValidator.EG_PASSPORT_ERROR);
        assertThat(errors(flight("AirSMCairo"), List.of(adult(1, "Omar", "Samir", passport("A12345678"))))).isEmpty();
    }

    @Test
    void expiredPassportOnInternationalTrip() {
        PassengerInput p = adult(1, "Omar", "Samir", new PassengerInput.Document(1, "A1", LocalDate.of(2026, 12, 31)));
        assertThat(errors(flight("Svc"), List.of(p))).containsEntry("passport_0", PassengerValidator.PASSPORT_EXPIRED);
        PassengerInput noDoc = adult(1, "Omar", "Samir", null);
        assertThat(errors(flight("Svc"), List.of(noDoc))).containsEntry("passport_0",
                PassengerValidator.PASSPORT_EXPIRY_REQUIRED);
    }

    @Test
    void domesticTripSkipsDocumentRules() {
        ConfirmedFlight flight = PaxTestFlights.flight("Svc", TripType.ONE_WAY, LocalDateTime.of(2027, 1, 10, 8, 0),
                ConfirmedOfferFlags.NONE, null, 1, 0, 0, "CAI", "HRG");
        assertThat(PassengerValidator.errors(flight, List.of(adult(1, "Omar", "Samir", null)), false, COUNTRIES,
                TODAY)).isEmpty();
    }

    @Test
    void validateThrowsLegacyErrorModel400() {
        assertThatThrownBy(() -> PassengerValidator.validate(flight("Svc"),
                List.of(adult(1, null, "Samir", passport("A1"))), true, COUNTRIES, TODAY))
                .isInstanceOf(LegacyErrorModelException.class)
                .hasMessage("- fname_0 : name cannot be null ,")
                .extracting("status").isEqualTo(400);
    }
}
