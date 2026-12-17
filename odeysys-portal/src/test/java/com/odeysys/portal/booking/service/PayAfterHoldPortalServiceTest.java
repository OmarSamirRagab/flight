package com.odeysys.portal.booking.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.PayAfterHoldFareConfirmResponse;
import com.odeysys.portal.booking.dto.PayAfterHoldRequest;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PayAfterHoldPortalServiceTest {

    private static final PortalSessionUser USER = PortalSessionUser.builder().userId(7).userType(3).agencyCode("AGN1")
            .agencyCurrency("EGP").agentId("11").branchId("12").bookingFrom(1).roundUpStatus(1).actualDecimalCount(2)
            .products(List.of(new PortalSessionUser.Product(1, "FL"))).build();

    private PayAfterHoldService service;
    private SearchResponseMapper mapper;
    private PayAfterHoldPortalService portal;

    @BeforeEach
    void setUp() {
        service = mock(PayAfterHoldService.class);
        mapper = mock(SearchResponseMapper.class);
        portal = new PayAfterHoldPortalService(service, mapper, mock(PaymentModePolicy.class),
                mock(BookingPaymentPortalService.class), mock(HoldBookingPortalService.class));
    }

    private static FlightOffer offer(String selling) {
        return new FlightOffer("AJet", null, 42, null, List.of(), List.of(), null, null, null, false, true, null,
                new FlightOffer.Pricing(Map.of(), BigDecimal.ZERO, new BigDecimal("4"), BigDecimal.ZERO,
                        new BigDecimal(selling), new BigDecimal("7"), null));
    }

    private void quote(String stored, String repriced) {
        quote(stored, repriced, BigDecimal.ZERO);
    }

    private void quote(String stored, String repriced, BigDecimal extras) {
        HeldBookingRepository.Book book = mock(HeldBookingRepository.Book.class);
        when(book.agentMarkup()).thenReturn(new BigDecimal("5"));
        when(service.quote(any(), eq(200L))).thenReturn(new PayAfterHoldService.Quote(book, TripType.ONE_WAY,
                offer(stored), offer(repriced), "QTOK", extras));
    }

    @Test
    void anUnchangedPriceIsEqualAndTheAgentPaysWithoutTheMarkups() {
        quote("132.40", "132.40");
        PayAfterHoldFareConfirmResponse response = portal.fareConfirm(USER, new PayAfterHoldRequest(200L, null,
                null, null));
        // 132.40 + agency 7 + agent 5 - discount 4
        assertThat(response.oldPrice().amount()).isEqualByComparingTo("141");
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("141");
        assertThat(response.fareStatus()).isEqualTo(2);
        assertThat(response.flight()).isNull();
        assertThat(response.flightToken()).isEqualTo("QTOK");
        assertThat(response.totalAmountAfterHold().amount()).isEqualByComparingTo("128.40");
        verify(mapper, never()).mapOffers(any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    void aHigherPriceIsUpWithTheNewOffer() {
        quote("132", "140");
        PayAfterHoldFareConfirmResponse response = portal.fareConfirm(USER, new PayAfterHoldRequest(200L, null,
                null, null));
        assertThat(response.fareStatus()).isEqualTo(0);
        verify(mapper).mapOffers(any(), eq(TripType.ONE_WAY), eq(1), eq(2), eq(new BigDecimal("5")));
    }

    @Test
    void requestsWithoutWhatTheyNeedAreRefused() {
        assertThatThrownBy(() -> portal.fareConfirm(USER, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> portal.pay(USER, " ", new PayAfterHoldRequest(200L,
                new BookAndPayRequest.PaymentChoice(2, 0.0), null, null), "s"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        PortalSessionUser noFlights = PortalSessionUser.builder().userId(7).agencyCode("AGN1").products(List.of())
                .build();
        assertThatThrownBy(() -> portal.fareConfirm(noFlights, new PayAfterHoldRequest(200L, null, null, null)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        verify(service, never()).quote(any(), anyLong());
    }

    @Test
    void theExtrasOfTheHoldAreShownInEveryPrice() {
        quote("132.40", "132.40", new BigDecimal("30.50"));
        PayAfterHoldFareConfirmResponse response = portal.fareConfirm(USER, new PayAfterHoldRequest(200L, null,
                null, null));
        // 141 + 30.50, shown in whole units as legacy
        assertThat(response.oldPrice().amount()).isEqualByComparingTo("172");
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("172");
        assertThat(response.totalAmountAfterHold().amount()).isEqualByComparingTo("158.90");
    }
}
