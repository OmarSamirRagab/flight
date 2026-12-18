package com.odeysys.portal.quotation.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareConfirmationOffer;
import com.odeysys.portal.booking.dto.FareConfirmationPriceDetails;
import com.odeysys.portal.booking.dto.FareConfirmationRequest;
import com.odeysys.portal.flight.repository.FlightLookupRepository.AirportName;
import com.odeysys.portal.flight.service.FlightLookupService;
import com.odeysys.portal.quotation.dto.QuotationPax;
import com.odeysys.portal.quotation.dto.SendQuoteRequest;
import com.odeysys.portal.quotation.repository.QuotationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuotationMailServiceTest {

    private final OfferStore offerStore = mock(OfferStore.class);
    private final QuotationRepository repository = mock(QuotationRepository.class);
    private final MailService mailService = mock(MailService.class);
    private final FlightLookupService lookups = mock(FlightLookupService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-17T08:30:00Z"), ZoneId.of("UTC"));
    private final QuotationMailService service = new QuotationMailService(offerStore, repository,
            new QuoteMailRenderer(lookups, clock), mailService);
    private final PortalSessionUser user = PortalSessionUser.builder().userId(7).agencyCode("AGN1")
            .agencyName("Best Travel").branchCode("BR1").brandId("1").email("agent@x.com").phoneNumber("0100")
            .roundUpStatus(0).actualDecimalCount(2).build();

    private static FlightOffer offer() {
        LocalDateTime dep = LocalDateTime.of(2027, 1, 10, 8, 0);
        FlightOffer.Segment segment = new FlightOffer.Segment("CAI", "JED", dep, dep.plusMinutes(145), "2", "1", 145,
                "MS", "641", "MS", "641", "320", new FlightOffer.SegmentFare("Y", "K", null));
        return new FlightOffer("Galileo", 0, 42, null, List.of(new FlightOffer.Journey("CAI", "JED", 0, "Economy",
                "MS", List.of(segment), new FlightOffer.JourneyFare(null, null, null,
                List.of(new FlightOffer.Baggage(PaxType.ADT, "2 Pieces", "7 Kg"))))),
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 2, new BigDecimal("1000"), new BigDecimal("300"))),
                new FlightOffer.Price(new BigDecimal("1000"), new BigDecimal("300"), new BigDecimal("1300"), "EGP",
                        BigDecimal.ONE, "EGP", BigDecimal.ONE), null, null, false, false,
                new SupplierOfferState("ndc", "S", "EGY", "r", "o", List.of("J")),
                new FlightOffer.Pricing(Map.of(PaxType.ADT, new FlightOffer.PaxCharges(new BigDecimal("50"),
                        BigDecimal.ZERO, new BigDecimal("20"))), new BigDecimal("50"), BigDecimal.ZERO,
                        new BigDecimal("20"), new BigDecimal("1370.40"), new BigDecimal("10"), null));
    }

    private static SendQuoteRequest request(String phone, List<String> emails) {
        return new SendQuoteRequest(new FareConfirmationRequest(Map.of("OFF1", new FareConfirmationOffer(
                new FareConfirmationPriceDetails(new Money(new BigDecimal("4"), "EGP"))))),
                new QuotationPax("John", "Doe", emails, phone, null, true));
    }

    @BeforeEach
    void setUp() {
        when(lookups.airportNames(any())).thenReturn(Map.of("CAI", new AirportName("Cairo Intl", "Cairo"),
                "JED", new AirportName("King Abdulaziz", "Jeddah")));
        when(lookups.airlineNames(any())).thenReturn(Map.of("MS", "EgyptAir"));
        when(offerStore.find("OFF1", "AGN1")).thenReturn(Optional.of(new OfferStore.StoredOffer("OFF1", "AGN1", 7,
                new FlightSearchQuery(TripType.ONE_WAY, List.of(new FlightSearchQuery.Leg("CAI", "JED",
                        LocalDate.of(2027, 1, 10), "Economy", List.of())), 2, 0, 0), offer())));
        when(repository.findBranchEmail("BR1")).thenReturn(Optional.of(Optional.of("branch@x.com")));
        when(repository.findBrandName("1")).thenReturn(Optional.of("Odeysys"));
        when(mailService.sendHtml(anyString(), anyString(), anyList())).thenReturn(true);
    }

    @Test
    void mailsTheStoredOfferRenderedLikeLegacy() {
        assertThat(service.send(user, request("+20-100", List.of("c@x.com"))).message())
                .isEqualTo("Your quotation has been sent.");

        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(mailService).sendHtml(eq("NDC || Flight Quotation"), html.capture(), eq(List.of("c@x.com")));
        assertThat(html.getValue())
                .contains("2026-12-17", "08:30:00", "Best Travel", "agent@x.com", ">User<")
                .contains("Cairo", "King Abdulaziz", "EgyptAir", "MS-641", "2027-01-10", "08:00:00",
                        "Economy")
                // base 1000 + markup 50 + agency and agent markups (10 + 4) for 2 passengers
                .contains("Base Price ( 2 Adt )", "1,064.00 EGP", "300.00 EGP")
                .contains("20.00 EGP")
                // selling 1370.40 + agency 10 + agent 4, up to a whole unit
                .contains("1,385.00 EGP")
                .contains("5-7 Kg", "2 Pieces")
                .doesNotContain("depCityName", "baseFareAmt", "TotalFareAmt")
                .endsWith("</body>");
    }

    @Test
    void branchWithoutEmailOrUnknownBranch() {
        when(repository.findBranchEmail("BR1")).thenReturn(Optional.of(Optional.empty()));
        assertThat(service.send(user, request("+20-100", List.of("c@x.com"))).message())
                .isEqualTo("There is no email configured in your branch. Please Contact your Branch admin.");
        when(repository.findBranchEmail("BR1")).thenReturn(Optional.empty());
        assertThat(service.send(user, request("+20-100", List.of("c@x.com"))).message())
                .isEqualTo("Quotation could not be sent, due to some technical errors.");
        verify(mailService, never()).sendHtml(anyString(), anyString(), anyList());
    }

    @Test
    void badPassengerOrUnknownOfferIsTheLegacyConflict() {
        for (SendQuoteRequest bad : List.of(request("100", List.of("c@x.com")), request("+20-1", List.of()),
                new SendQuoteRequest(null, new QuotationPax("A", "B", List.of("c@x.com"), "+20-1", null, true)))) {
            assertThatThrownBy(() -> service.send(user, bad))
                    .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(409);
                        assertThat(e.getMessage()).isEqualTo("Failed to prepare data for quote.");
                    });
        }
        when(offerStore.find("OFF1", "AGN1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.send(user, request("+20-100", List.of("c@x.com"))))
                .isInstanceOf(LegacyErrorModelException.class);
        verify(mailService, never()).sendHtml(anyString(), anyString(), anyList());
    }

    @Test
    void aMailTheServiceRefusedStillAnswersSentAsLegacy() {
        when(mailService.sendHtml(anyString(), anyString(), anyList())).thenReturn(false);

        assertThat(service.send(user, request("+20-100", List.of("c@x.com"))).message())
                .isEqualTo("Your quotation has been sent.");
    }
}
