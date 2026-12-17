package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.reissue.ReissueFixtures;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.ReissueRule;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import com.odeysys.common.reissue.repository.ReissueRepository;
import com.odeysys.common.reissue.repository.ReissueRepository.BookRow;
import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The checks every reissue step runs again. */
class ReissueGuardsTest {

    private final ReissueRepository repository = mock(ReissueRepository.class);
    private final BookingDetailsRepository bookings = mock(BookingDetailsRepository.class);
    private final BookingActionsRepository actions = mock(BookingActionsRepository.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final ReissueLockStore locks = mock(ReissueLockStore.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final ReissueGuards guards = new ReissueGuards(repository, bookings, actions, settings, locks, accounts);

    @BeforeEach
    void reissuable() {
        var booking = ReissueFixtures.booking("TravelportNdc");
        when(repository.book(REF)).thenReturn(Optional.of(booking.book()));
        when(bookings.segments(any())).thenReturn(booking.segments());
        when(bookings.legs(any())).thenReturn(booking.legs());
        when(bookings.passengers(any())).thenReturn(booking.passengers());
        when(bookings.paxSegments(any())).thenReturn(booking.paxSegments());
        when(bookings.invoices(any())).thenReturn(booking.invoices());
        when(settings.isActionEnabled(ReissueGuards.ENABLE_AUTO_REISSUE_PORTAL)).thenReturn(true);
        when(repository.agentBookingStatus(REF)).thenReturn(Optional.of(2));
        when(actions.isAutoReissueCredential("AGN1", 12)).thenReturn(true);
    }

    @Test
    void aReissuableBookingPasses() {
        ReissueGuards.Context context = guards.guard(REF, ReissueFixtures.actor());
        assertThat(context.supplierCapable()).isTrue();
        assertThat(context.booking().segments()).extracting(s -> s.segmentNo()).containsExactly(1, 2);
        assertThat(context.booking().pccId()).isEqualTo(12);
    }

    @Test
    void unknownBookingIs404AndAnotherAgencysIs401() {
        assertThatThrownBy(() -> guards.guard("NOPE", ReissueFixtures.actor())).isInstanceOf(NotFoundException.class)
                .hasMessage(ReissueMessages.BOOKING_NOT_FOUND);
        when(repository.book(REF)).thenReturn(Optional.of(new BookRow(7, REF, "O", "OTHER", "BR1", 2, 0, "Sabre", 1,
                "EGP", null)));
        assertThatThrownBy(() -> guards.guard(REF, ReissueFixtures.actor()))
                .isInstanceOf(LegacyErrorModelException.class)
                .satisfies(e -> assertThat(((LegacyErrorModelException) e).getStatus()).isEqualTo(401));
    }

    @Test
    void rulesAreCheckedInLegacyOrder() {
        when(actions.isAutoReissued(REF)).thenReturn(true);
        assertRule(ReissueRule.ALREADY_REISSUED, 409);
        when(actions.isAutoReissueCredential("AGN1", 12)).thenReturn(false);
        assertRule(ReissueRule.CREDENTIAL_NOT_ALLOWED, 403);
        when(actions.hasRefundRequest(REF)).thenReturn(true);
        assertRule(ReissueRule.ALREADY_REFUNDED, 409);
        when(repository.agentBookingStatus(REF)).thenReturn(Optional.of(14));
        assertRule(ReissueRule.OPEN_REQUEST, 409);
        when(repository.agentBookingStatus(REF)).thenReturn(Optional.empty());
        assertRule(ReissueRule.NOT_TICKETED_DOCUMENT, 409);
        when(settings.isActionEnabled(ReissueGuards.ENABLE_AUTO_REISSUE_PORTAL)).thenReturn(false);
        assertRule(ReissueRule.AUTO_REISSUE_DISABLED, 403);
    }

    @Test
    void aBookingThatIsNoLongerBookedOrOnlineIsRefused() {
        when(repository.book(REF)).thenReturn(Optional.of(new BookRow(7, REF, "O", "AGN1", "BR1", 7, 0, "Sabre", 1,
                "EGP", null)));
        assertRule(ReissueRule.NOT_BOOKED, 409);
        when(repository.book(REF)).thenReturn(Optional.of(new BookRow(7, REF, "O", "agn1", "BR1", 2, 2, "Sabre", 1,
                "EGP", null)));
        assertRule(ReissueRule.NOT_ONLINE, 409);
    }

    @Test
    void noCredentialAndAFailedLookupAreRefused() {
        when(bookings.invoices(any())).thenReturn(List.of());
        assertRule(ReissueRule.NO_CREDENTIAL, 409);
        when(actions.hasRefundRequest(REF)).thenThrow(new IllegalStateException("db down"));
        assertThatThrownBy(() -> guards.guard(REF, ReissueFixtures.actor()))
                .isInstanceOf(InternalServerException.class);
    }

    @Test
    void anotherUsersLockIs409() {
        when(locks.heldByAnotherUser(REF, "55")).thenReturn(true);
        assertThatThrownBy(() -> guards.guard(REF, ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER)
                .satisfies(e -> assertThat(((AppException) e).getHttpStatus()).isEqualTo(409));
    }

    @Test
    void aSupplierWithoutAutoReissueIsNotCapable() {
        when(repository.book(REF)).thenReturn(Optional.of(ReissueFixtures.book("AJet")));
        assertThat(guards.guard(REF, ReissueFixtures.actor()).supplierCapable()).isFalse();
    }

    private void assertRule(ReissueRule rule, int status) {
        assertThatThrownBy(() -> guards.guard(REF, ReissueFixtures.actor())).hasMessage(rule.message())
                .satisfies(e -> assertThat(((AppException) e).getHttpStatus()).isEqualTo(status));
    }
}
