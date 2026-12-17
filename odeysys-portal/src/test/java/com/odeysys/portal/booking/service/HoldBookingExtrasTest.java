package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.service.HoldBookingService;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndHoldRequest;
import com.odeysys.portal.booking.dto.PassengerData;
import com.odeysys.portal.booking.dto.PassengerName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** A hold does not send the chosen extras yet, so it must not be made with them. */
class HoldBookingExtrasTest {

    @Test
    void aHoldWithSelectedExtrasIsRefusedBeforeAnythingIsBooked() {
        PassengerDetailsPortalService passengerDetails = mock(PassengerDetailsPortalService.class);
        HoldBookingService holdService = mock(HoldBookingService.class);
        SelectedExtrasService extrasService = mock(SelectedExtrasService.class);
        when(passengerDetails.load(any(), eq("TOK"))).thenReturn(mock(ConfirmedFlight.class));
        when(extrasService.select(eq("TOK"), any())).thenReturn(new SelectedExtras(List.of(
                new SelectedExtras.PassengerExtras("T1", PaxType.ADT, true, List.of(), List.of(), List.of(),
                        List.of(new SelectedSeat("c1", "1A", 0, "CAI", "JED", "S1", null, null, "s", "Z", 1))))));
        HoldBookingPortalService service = new HoldBookingPortalService(passengerDetails, holdService, extrasService,
                "ODY", "i");
        BookAndHoldRequest request = new BookAndHoldRequest(List.of(new PassengerData(1, 1, 0,
                new PassengerName("A", "B"), true, null, null, null, null, "EG", null, null, null, null, null)), false);

        assertThatThrownBy(() -> service.hold(PortalSessionUser.builder().userId(7).build(), "TOK", request))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo(HoldBookingPortalService.MSG_EXTRAS_NOT_SUPPORTED);
                });
        verifyNoInteractions(holdService);
    }
}
