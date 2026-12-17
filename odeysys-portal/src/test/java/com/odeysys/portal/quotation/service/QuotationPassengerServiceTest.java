package com.odeysys.portal.quotation.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quotation.dto.QuotePassenger;
import com.odeysys.portal.quotation.repository.QuotationRepository;
import com.odeysys.portal.quotation.repository.QuotationRepository.QuotePassengerRow;
import com.odeysys.portal.quotation.repository.QuotationRepository.QuoteSsrRow;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class QuotationPassengerServiceTest {

    private final QuotationRepository repository = mock(QuotationRepository.class);
    private final ConfirmedFlightLoader loader = mock(ConfirmedFlightLoader.class);
    private final PortalSessionUser user = PortalSessionUser.builder().userId(7).agencyCode("AGN1").agentId("11")
            .agencyCurrency("EGP").build();

    private QuotationPassengerService service(boolean enabled) {
        return new QuotationPassengerService(repository, loader, enabled);
    }

    private static Date day(int y, int m, int d) {
        return Date.from(LocalDate.of(y, m, d).atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    @Test
    void rebuildsPassengersAndExtrasOfTheAgencysQuote() {
        when(repository.quoteBelongsTo("Q1", "11")).thenReturn(true);
        when(repository.findQuotePassengers("Q1")).thenReturn(List.of(
                new QuotePassengerRow(1, "Mr", "John", "Doe", "16-09-1990", "j@x.com", "+20-1001234567", "P1",
                        "2030-01-31", "EG", 5, null),
                new QuotePassengerRow(2, "Infant", "Baby", "Doe", LocalDate.now().minusMonths(6).toString(), null,
                        null, null, null, "EG", null, "John Doe-j@x.com")));
        when(repository.findQuoteSsrs("Q1")).thenReturn(List.of(
                new QuoteSsrRow(1, 1, "", "", "20K", 0, 500.24, "20 Kg"),
                new QuoteSsrRow(1, 1, "CAI", "JED", "SFML", 1, 180.0, "Meal"),
                new QuoteSsrRow(1, 2, "CAI", "JED", "1A", 2, 90.0, "Window"),
                new QuoteSsrRow(1, 1, "CAI", "JED", "Value", 3, 900.0, "Value bundle")));
        when(repository.findPaxDocuments(5)).thenReturn(Optional.of(new QuotationRepository.PaxDocuments("P1", null)));

        List<QuotePassenger> result = service(true).passengers(user, " TOK ", "Q1");

        verify(loader).load("TOK", "AGN1", 7);
        QuotePassenger lead = result.getFirst();
        assertThat(lead.passengerType()).isEqualTo(1);
        assertThat(lead.title()).isZero();
        assertThat(lead.leadPassenger()).isTrue();
        assertThat(lead.dob()).isEqualTo(day(1990, 9, 16));
        assertThat(lead.phone()).isEqualTo(new QuotePassenger.Phone(1001234567L, "+20"));
        assertThat(lead.document()).isEqualTo(new QuotePassenger.Document(2, "P1", day(2030, 1, 31)));
        assertThat(lead.selectedPassengerId()).isEqualTo("5");
        assertThat(lead.flightServiceQuote().currency()).isEqualTo("EGP");
        QuotePassenger.ServiceQuoteData data = lead.flightServiceQuote().flightServiceQuote();
        assertThat(data.baggage().onwardJourney().options())
                .containsExactly(new QuotePassenger.BaggageOption("20 Kg", 500.24, null));
        // Segment 2 still goes onward: legacy never recognised a round trip there.
        assertThat(data.ancillaries().onwardRoutes()).hasSize(1);
        QuotePassenger.RouteAncillary route = data.ancillaries().onwardRoutes().getFirst();
        assertThat(route.route()).isEqualTo("CAI/JED");
        assertThat(route.meal().options().getFirst().mealCode()).isEqualTo("SFML");
        assertThat(route.seat().rows().getFirst().seats().getFirst().seatNumber()).isEqualTo("1A");
        assertThat(data.bundles().onwardJourney().getFirst().options().getFirst().bundleMetaData().bundleName())
                .isEqualTo("Value bundle");
        assertThat(data.ancillaries().returnRoutes()).isEmpty();

        QuotePassenger infant = result.get(1);
        assertThat(infant.passengerType()).isEqualTo(3);
        assertThat(infant.title()).isEqualTo(5);
        assertThat(infant.assignedTo()).isEqualTo(1);
        assertThat(infant.leadPassenger()).isFalse();
        assertThat(infant.phone()).isNull();
        assertThat(infant.document()).isEqualTo(new QuotePassenger.Document(1, null, null));
        assertThat(infant.flightServiceQuote().flightServiceQuote().baggage().onwardJourney().options()).isEmpty();
    }

    @Test
    void anotherAgencysQuoteIsUnauthorized() {
        when(repository.quoteBelongsTo("Q1", "11")).thenReturn(false);

        assertThatThrownBy(() -> service(true).passengers(user, "TOK", "Q1"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
    }

    @Test
    void blankTokenAndSwitchedOff() {
        assertThatThrownBy(() -> service(true).passengers(user, " ", "Q1"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> service(false).passengers(user, "TOK", "Q1"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(503));
        verifyNoInteractions(loader, repository);
    }

    @Test
    void legacyDateAndPhoneParsing() {
        assertThat(QuotationPassengerService.parseDate("1994-08-02")).isEqualTo(day(1994, 8, 2));
        assertThat(QuotationPassengerService.parseDate("02/08/1994")).isEqualTo(day(1994, 8, 2));
        assertThat(QuotationPassengerService.parseDate("garbage")).isNull();
        assertThat(QuotationPassengerService.phone("100")).isEqualTo(new QuotePassenger.Phone(100, null));
        assertThat(QuotationPassengerService.phone("+20-x")).isEqualTo(new QuotePassenger.Phone(0, "+20"));
        assertThat(QuotationPassengerService.titleCode("MRS")).isEqualTo(2);
        assertThat(QuotationPassengerService.titleCode(null)).isEqualTo(-1);
    }
}
