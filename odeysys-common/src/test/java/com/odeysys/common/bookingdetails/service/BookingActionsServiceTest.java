package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.ItineraryItem.Passenger;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository.ConfigAirlineRow;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository.VoidConfigRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The action buttons and the void window. */
class BookingActionsServiceTest {

    /** 10:00 in the UAE. */
    private static final Instant CREATED = Instant.parse("2026-12-16T06:00:00Z");
    private static final Instant SAME_DAY = Instant.parse("2026-12-16T19:59:00Z");
    private static final Instant NEXT_DAY = Instant.parse("2026-12-16T20:00:00Z");

    private final BookingActionsRepository repository = mock(BookingActionsRepository.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final VoidEligibilityService eligibility = new VoidEligibilityService(repository);
    private final VoidEligibilityService voidAnswer = mock(VoidEligibilityService.class);
    private final BookingActionsService service = new BookingActionsService(repository, voidAnswer, settings);

    @BeforeEach
    void everythingAllowed() {
        when(repository.agencyGroupId("AGN1")).thenReturn(Optional.of(70));
        when(repository.voidConfigs(70, 12)).thenReturn(List.of(config(1, false, null, true)));
        when(repository.airportGmt("DXB")).thenReturn(Optional.of(4.0));
        when(repository.credentialCountryCode(12)).thenReturn(Optional.of("AE"));
        when(repository.isAgencyRefundAllowed("AGN1")).thenReturn(true);
        when(repository.refundedOrInProgressPassengers("R")).thenReturn(Set.of());
        when(repository.isAutoReissueCredential("AGN1", 12)).thenReturn(true);
        when(settings.isActionEnabled(BookingActionsService.ENABLE_AUTO_REISSUE_PORTAL)).thenReturn(true);
        when(voidAnswer.isAllowed(any())).thenReturn(true);
    }

    @Test
    void voidEndsWithTheBookingDayInTheCredentialsCountry() {
        assertThat(eligibility.isAllowed(booking("Sabre", 2, 0, "MS", "MS"), SAME_DAY)).isTrue();
        assertThat(eligibility.isAllowed(booking("Sabre", 2, 0, "MS", "MS"), NEXT_DAY)).isFalse();
    }

    @Test
    void voidEndsTheConfiguredHoursBeforeDeparture() {
        // departure 2026-12-17 01:00 in Dubai = 21:00Z
        when(repository.voidConfigs(70, 12)).thenReturn(List.of(config(1, false, 3, true)));
        assertThat(eligibility.isAllowed(booking("Sabre", 2, 0, "MS", "MS"), Instant.parse("2026-12-16T17:59:00Z")))
                .isTrue();
        assertThat(eligibility.isAllowed(booking("Sabre", 2, 0, "MS", "MS"), Instant.parse("2026-12-16T18:00:00Z")))
                .isFalse();
    }

    @Test
    void voidNeedsACoveringConfigurationThatAcceptsTheBooking() {
        BookingRows codeShare = booking("Sabre", 2, 0, "MS", "EK");
        assertThat(eligibility.isAllowed(codeShare, SAME_DAY)).isFalse();
        when(repository.voidConfigs(70, 12)).thenReturn(List.of(config(1, true, null, true)));
        assertThat(eligibility.isAllowed(codeShare, SAME_DAY)).isTrue();

        BookingRows ms = booking("Sabre", 2, 0, "ms ", "MS");
        when(repository.voidConfigs(70, 12)).thenReturn(List.of(config(1, true, null, false)));
        when(repository.voidConfigAirlines(any())).thenReturn(List.of(new ConfigAirlineRow(5, "EK")));
        assertThat(eligibility.isAllowed(ms, SAME_DAY)).isFalse();
        when(repository.voidConfigAirlines(any())).thenReturn(List.of(new ConfigAirlineRow(5, "MS")));
        assertThat(eligibility.isAllowed(ms, SAME_DAY)).isTrue();

        when(repository.voidConfigs(70, 12)).thenReturn(List.of(config(0, true, null, true)));
        assertThat(eligibility.isAllowed(ms, SAME_DAY)).isFalse();
        when(repository.voidConfigs(anyInt(), anyInt())).thenThrow(new IllegalStateException("db"));
        assertThat(eligibility.isAllowed(ms, SAME_DAY)).isFalse();
    }

    @Test
    void aCountryWithSeveralZonesUsesTheOneWhoseDayEndsFirst() {
        assertThat(VoidEligibilityService.zoneOf("us", CREATED).orElseThrow().getRules().getOffset(CREATED)
                .getTotalSeconds()).isEqualTo(-5 * 3600);
        assertThat(VoidEligibilityService.zoneOf("ZZ", CREATED)).isEmpty();
    }

    @Test
    void voidHidesTheRefundButton() {
        BookingActionsService.Result result = actions(booking("Sabre", 2, 0, "MS", "MS"), passenger(1, 2, null));

        assertThat(result.actions().isVoidVisible()).isTrue();
        assertThat(result.actions().isVoidDisabled()).isFalse();
        assertThat(result.actions().showAutoRefundBtn()).isFalse();
        assertThat(result.actions().showViewTicket()).isTrue();
        assertThat(result.actions().canAutoReissue()).isTrue();
        assertThat(result.passengers().getFirst().voidAllowed()).isTrue();
        assertThat(result.passengers().getFirst().autoRefundAllowed()).isTrue();
    }

    @Test
    void refundIsOfferedWhenVoidIsNot() {
        when(voidAnswer.isAllowed(any())).thenReturn(false);
        assertThat(actions(booking("Sabre", 2, 0, "MS", "MS"), passenger(1, 2, null)).actions().showAutoRefundBtn())
                .isTrue();
        assertThat(actions(booking("Galileo", 2, 0, "MS", "MS"), passenger(1, 2, null)).actions()
                .showAutoRefundBtn()).isFalse();
        when(repository.isReissueRelated("R")).thenReturn(true);
        assertThat(actions(booking("Sabre", 2, 0, "MS", "MS"), passenger(1, 2, null)).actions().showAutoRefundBtn())
                .isFalse();
    }

    @Test
    void passengersAlreadyRefundedAreLeftOut() {
        when(repository.refundedOrInProgressPassengers("R")).thenReturn(Set.of(1));
        BookingActionsService.Result result = actions(booking("Sabre", 2, 0, "MS", "MS"), passenger(1, 2, null));
        assertThat(result.actions().isVoidVisible()).isFalse();
        assertThat(result.passengers().getFirst().autoRefundAllowed()).isFalse();

        when(repository.refundedOrInProgressPassengers("R")).thenThrow(new IllegalStateException("db"));
        result = actions(booking("Sabre", 2, 0, "MS", "MS"), passenger(1, 8, null));
        assertThat(result.actions().isVoidVisible()).isFalse();
        assertThat(result.actions().showRefundDetailBtn()).isFalse();
    }

    @Test
    void cancelledPassengerCanRequestARefundUnlessRejected() {
        assertThat(actions(booking("Sabre", 9, 0, "MS", "MS"), passenger(1, 8, 1)).actions().showRefundDetailBtn())
                .isTrue();
        assertThat(actions(booking("Sabre", 9, 0, "MS", "MS"), passenger(1, 8, 7)).actions().showRefundDetailBtn())
                .isFalse();
    }

    @Test
    void autoReissueNeedsAnOnlineBookingWithoutRequests() {
        assertThat(actions(booking("Sabre", 2, 1, "MS", "MS"), passenger(1, 2, null)).actions().canAutoReissue())
                .isFalse();
        when(repository.hasRefundRequest("R")).thenReturn(true);
        assertThat(actions(booking("Sabre", 2, 0, "MS", "MS"), passenger(1, 2, null)).actions().canAutoReissue())
                .isFalse();
    }

    @Test
    void releasePnrOnlyForAVoidedGdsBookingNotYetReleased() {
        assertThat(actions(booking("Sabre", 12, 0, "MS", "MS"), passenger(1, 12, null)).actions()
                .showReleasePnrBtn()).isTrue();
        assertThat(actions(booking("AJet", 12, 0, "MS", "MS"), passenger(1, 12, null)).actions()
                .showReleasePnrBtn()).isFalse();
        when(repository.isPnrReleased("R")).thenReturn(true);
        assertThat(actions(booking("Sabre", 12, 0, "MS", "MS"), passenger(1, 12, null)).actions()
                .showReleasePnrBtn()).isFalse();
    }

    private BookingActionsService.Result actions(BookingRows booking, Passenger passenger) {
        return service.actions(booking, 2, List.of(passenger));
    }

    private static VoidConfigRow config(int supplierType, boolean codeShare, Integer hours, boolean allAirlines) {
        return new VoidConfigRow(5, supplierType, codeShare, hours, allAirlines, false);
    }

    private static BookingRows booking(String supplier, int status, int type, String seller, String operator) {
        return new BookingRows(
                new FlightBookRow(7, "R", "O", "AGN1", "BR1", "DXB", "CAI", 1, 1, status, type, "AED", null,
                        Timestamp.from(CREATED), 55, supplier, false, null),
                List.of(new SegmentRow(7, 1, "DXB", "CAI", null, "Y", 1, "ABC123", "SPPNR1", null, status, 1, seller,
                        operator)),
                List.of(new LegRow(7, 1, 1, "DXB", "CAI", "2026-12-17", "2026-12-17", "1:00", "03:00", seller, "911",
                        null, null, null, 0, "Y", operator, null)),
                List.of(new PaxSegmentRow(7, 1, 1, "T", status, 100.0)),
                List.of(new InvoiceRow(7, "INV", 0, 0, 0, 0, 12)));
    }

    private static Passenger passenger(int no, int status, Integer refundStatus) {
        return new Passenger(1, "Ahmed", "Hassan", 30, 0, 0, null, null, null, null, "T", null, null, "R", null, null,
                1, null, 0, 0, status, no, null, refundStatus, null, 100.0, false, false, false, true);
    }
}
