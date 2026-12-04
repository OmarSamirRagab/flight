package com.odeysys.portal.booking.service;

import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.portal.booking.dto.PassengerData;
import com.odeysys.portal.booking.dto.PassengerDocument;
import com.odeysys.portal.booking.dto.PassengerName;
import com.odeysys.portal.booking.dto.PassengerPhone;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AddPaxPortalServiceTest {

    private static PassengerData passenger(String dob, String expiry, String number) {
        return new PassengerData(1, 1, 0, new PassengerName("John", "Doe"), true, dob, "j@x",
                new PassengerPhone("20", number), new PassengerDocument(1, "A1", expiry), "EG", null, null, null, null,
                null);
    }

    @Test
    void mapsThePassengerAsLegacyRead() {
        PassengerInput input = AddPaxPortalService.toInputs(List.of(passenger("1990-05-01", "", "0100 "))).getFirst();
        assertThat(input.dob()).isEqualTo(LocalDate.of(1990, 5, 1));
        assertThat(input.document().expirationDate()).isNull();
        assertThat(input.phoneNumber()).isEqualTo("100");
        assertThat(input.firstName()).isEqualTo("John");
    }

    @Test
    void malformedDatesAreABadRequestNamingTheField() {
        assertThatThrownBy(() -> AddPaxPortalService.toInputs(List.of(passenger("01/05/1990", "2030-13-01", "1"))))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getDetails())
                        .extracting(ErrorDetail::field)
                        .containsExactly("passengers[0].dob", "passengers[0].document.expirationDate"));
    }
}
