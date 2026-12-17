package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.Fares;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.reissue.ReissueFixtures;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.dto.ReissueGraph;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueGraph.Pricing;
import com.odeysys.common.reissue.dto.ReissueReviewResponse;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueHoldStore.HeldOffer;
import com.odeysys.common.reissue.repository.ReissueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static com.odeysys.common.reissue.service.ReissueEligibilityServiceTest.JSON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The review: the booking as it stands beside the held offer. */
class ReissueReviewServiceTest {

    private final ReissueGuards guards = mock(ReissueGuards.class);
    private final ReissueHoldService holds = mock(ReissueHoldService.class);
    private final ReissueRepository repository = mock(ReissueRepository.class);
    private final PricingDataRepository pricingData = mock(PricingDataRepository.class);
    private final ReissueReviewService service = new ReissueReviewService(guards, holds, repository,
            new ReissueOfferMapper(mock(ExchangeRateService.class), repository, pricingData));
    private HeldOffer held;

    @BeforeEach
    void setUp() {
        ReissueBooking fixture = ReissueFixtures.booking("TravelportNdc");
        Fares adult = new Fares(1000.0, 50.0, 10.0, 20.0, 300.0, null);
        Fares infant = new Fares(100.0, null, null, null, 0.0, null);
        ReissueBooking booking = new ReissueBooking(fixture.book(), null, fixture.segments(), fixture.legs(),
                fixture.passengers(), List.of(
                new PaxSegmentRow(7, 1, 1, "0771234567890", 2, 1340.0, null, adult),
                new PaxSegmentRow(7, 2, 1, "0771234567890", 2, 1340.0, null, adult),
                new PaxSegmentRow(7, 1, 2, "0771234567891", 2, 100.0, null, infant),
                new PaxSegmentRow(7, 2, 2, "0771234567891", 2, 100.0, null, infant)), fixture.invoices());
        when(guards.guard(REF, ReissueFixtures.actor()))
                .thenReturn(new ReissueGuards.Context(ReissueFixtures.actor(), booking, true));
        when(repository.journeyExtras(7)).thenReturn(Map.of(1, new ReissueRepository.JourneyExtras(1, "23K", null,
                "10K", "7K", null, null, "MS")));
        when(repository.legEquipment(7)).thenReturn(Map.of("1-1", "320"));
        when(repository.invoiceExtras(7)).thenReturn(Optional.of(new ReissueRepository.InvoiceExtras("Public", 30.0,
                1470.0, "EGP")));
        when(repository.airports(any())).thenReturn(Map.of(
                "CAI", new ReissueRepository.AirportRow("CAI", "Cairo Intl", "Cairo", "Egypt", 1, 64)));
        when(pricingData.airlines(any())).thenReturn(Map.of("MS", new PricingDataRepository.Airline("EgyptAir", 1)));
        Money total = new Money(new BigDecimal("3100.0"), "EGP");
        Pricing pricing = new Pricing(new Money(new BigDecimal("-1500.0"), "EGP"), null, null, null,
                new Money(new BigDecimal("1500.0"), "EGP"), total, List.of());
        held = new HeldOffer(REF, "55", "H1", new Graph(Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of("O1", new Offer(List.of(), List.of(), null, null, null, pricing)), "RoundTrip"), "R-2", "O1",
                false, ReissueSession.now() + 600);
        when(holds.ownedHeldOffer(REF, "TKN", "55")).thenReturn(held);
    }

    @Test
    void theBookingIsPricedFromItsOwnRowsAndTheNewOfferShowsTheMarkupInTheBase() {
        ReissueReviewResponse response = service.review(REF, "TKN", ReissueFixtures.actor());

        Graph current = response.currentOffer();
        assertThat(current.tripType()).isEqualTo("RoundTrip");
        assertThat(current.journeys()).containsOnlyKeys("1", "2");
        assertThat(current.journeys().get("1").segmentReferenceIds()).containsExactly("1-1");
        assertThat(current.segments().get("1-1").departureDateTime()).isEqualTo("2027-03-05T10:00");
        assertThat(current.segments().get("2-1").departureDateTime()).isNull();
        assertThat(current.segments().get("1-1").origin().airportName()).isEqualTo("Cairo Intl");
        assertThat(current.segments().get("1-1").platingCarrier().name()).isEqualTo("EgyptAir");
        assertThat(current.segments().get("1-1").equipment()).isEqualTo("320");
        assertThat(current.baggageDetails()).containsOnlyKeys("1-ADT", "1-INF");
        assertThat(current.priceClasses().get("booked-fare").fareType()).isEqualTo("Public");

        ReissueGraph.PriceDetails price = current.offers().get("booked").priceDetails();
        assertThat(JSON.writeValueAsString(price)).isEqualTo("{\"totalTaxAndFeesAmount\":{\"amount\":300.00,"
                + "\"currency\":\"EGP\"},\"totalBaseAmount\":{\"amount\":1180.00,\"currency\":\"EGP\"},"
                + "\"discountAmount\":{\"amount\":20.00,\"currency\":\"EGP\"},\"serviceChargeAmount\":{\"amount\":10.00,"
                + "\"currency\":\"EGP\"},\"totalWithoutRuleEngineAmount\":{\"amount\":1480.00,\"currency\":\"EGP\"},"
                + "\"totalWithDiscountAmount\":{\"amount\":1460.00,\"currency\":\"EGP\"},"
                + "\"totalWithServiceChargeAmount\":{\"amount\":1490.00,\"currency\":\"EGP\"},"
                + "\"totalOfferAmount\":{\"amount\":1470.00,\"currency\":\"EGP\"},"
                + "\"totalOfferAmountRoundedUp\":{\"amount\":1470,\"currency\":\"EGP\"}}");
        List<ReissueGraph.PassengerFare> fares = current.offers().get("booked").passengerFareBreakdowns();
        assertThat(fares).extracting(ReissueGraph.PassengerFare::typeCode).containsExactly("ADT", "INF");
        // 1000 base + 50 markup + half of the 30 branch markup.
        assertThat(fares.getFirst().totalBaseAmount().amount()).isEqualByComparingTo("1065");
        assertThat(fares.getFirst().segmentDetails()).extracting(ReissueGraph.SegmentDetails::segmentReferenceId)
                .containsExactly("1-1", "2-1");
        assertThat(fares.getFirst().segmentDetails().getFirst().baggageDetailsReferenceId()).isEqualTo("1-ADT");
        assertThat(fares.getFirst().segmentDetails().get(1).baggageDetailsReferenceId()).isNull();

        Pricing shown = response.newOffer().offers().get("O1").reissuePricing();
        assertThat(shown.additionalTotalBaseAmount().amount()).isEqualByComparingTo("0");
        assertThat(shown.markup()).isNull();

        assertThat(JSON.writeValueAsString(response.passengers().getFirst())).isEqualTo("{\"sequence\":1,"
                + "\"passengerType\":1,\"title\":1,\"name\":{\"firstName\":\"Ali\",\"lastName\":\"Hassan\"},"
                + "\"leadPassenger\":true,\"dob\":\"1990-01-01\",\"email\":\"a@b.c\",\"phone\":{\"number\":100,"
                + "\"code\":\"20\"},\"document\":{\"type\":0,\"id\":\"P1\",\"expirationDate\":\"2030-01-01\"},"
                + "\"nationality\":\"EG\",\"ticketNumber\":\"0771234567890\"}");
        assertThat(response.passengers().get(1).assignedTo()).isEqualTo(1);
        assertThat(response.passengers().get(1).passengerType()).isEqualTo(3);
    }

    @Test
    void aHoldWithoutAPriceIsExpired() {
        when(holds.ownedHeldOffer(REF, "TKN", "55")).thenReturn(held.withSelectedOffer(held.selectedOffer()
                .withOffers(Map.of())));
        assertThatThrownBy(() -> service.review(REF, "TKN", ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.HELD_OFFER_EXPIRED);
    }
}
