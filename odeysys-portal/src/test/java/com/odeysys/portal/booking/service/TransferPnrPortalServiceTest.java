package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.service.BookedPassengersService;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.JourneyType;
import com.odeysys.common.flight.offer.OfferType;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import com.odeysys.portal.transferpnr.dto.TransferPnrViewResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransferPnrPortalServiceTest {

    private static final PortalSessionUser USER = PortalSessionUser.builder().userId(8).userType(3).agencyCode("AGN2")
            .agencyCurrency("EGP").agentId("21").branchId("22").roundUpStatus(1).actualDecimalCount(2)
            .transferPnr(true).build();

    @Test
    void theTargetSeesTheNewPriceWithoutAgentMarkupAndTheSendersPassengers() {
        TransferPnrService service = mock(TransferPnrService.class);
        SearchResponseMapper mapper = mock(SearchResponseMapper.class);
        BookedPassengersService passengers = mock(BookedPassengersService.class);
        FlightOffer offer = new FlightOffer("AJet", null, 42, null, List.of(), List.of(), null, null, null, false, true,
                null, new FlightOffer.Pricing(Map.of(), BigDecimal.ZERO, new BigDecimal("4"), BigDecimal.ZERO,
                new BigDecimal("132.40"), new BigDecimal("7"), null));
        PayAfterHoldService.Quote quote = new PayAfterHoldService.Quote(mock(HeldBookingRepository.Book.class),
                TripType.ONE_WAY, offer, offer, "QTOK", new BigDecimal("10"));
        TransferPnrService.Caller caller = new TransferPnrService.Caller(8, 3, "AGN2", null, true);
        when(service.view(eq(caller), any(), eq("ABC123"))).thenReturn(new TransferPnrService.View(
                new TransferPnrRepository.TransferRequest(5, "REF1", "ABC123", "AGN1", "AGN2", 0,
                        LocalDateTime.of(2026, 12, 1, 10, 0)), false, quote));
        OfferType shown = mock(OfferType.class);
        when(shown.journeyReferenceIds()).thenReturn(List.of("J1"));
        JourneyType journey = mock(JourneyType.class);
        when(journey.segmentReferenceIds()).thenReturn(List.of("S1"));
        OffersResponse flight = mock(OffersResponse.class);
        when(flight.offers()).thenReturn(Map.of("O1", shown));
        when(flight.journeys()).thenReturn(Map.of("J1", journey));
        when(mapper.mapOffers(any(), eq(TripType.ONE_WAY), eq(1), eq(2), eq(BigDecimal.ZERO))).thenReturn(flight);
        PassengerInfo info = new PassengerInfo(null, null, null, null);
        when(passengers.load(eq("REF1"), eq("AGN1"), any(), anyInt(), anyInt()))
                .thenReturn(new BookedPassengersService.Result(List.of(), info));

        TransferPnrViewResponse view = new TransferPnrPortalService(service, mapper, passengers,
                mock(com.odeysys.portal.financial.service.PaymentModePolicy.class),
                mock(BookingPaymentPortalService.class), mock(HoldBookingPortalService.class))
                .view(USER, caller, "ABC123");

        // 132.40 + agency 7 - discount 4 + extras 10, whole amount
        assertThat(view.totalPrice().amount()).isEqualByComparingTo("146");
        assertThat(view.flightToken()).isEqualTo("QTOK");
        assertThat(view.requestOwner()).isFalse();
        assertThat(view.transferDate()).isEqualTo("2026-12-01 10:00:00.0");
        assertThat(view.passengerInfo()).isSameAs(info);
        assertThat(view.flightResponse()).isSameAs(flight);
    }

    @Test
    void theTargetPaysAsTheNewOwnerWithItsOwnPayer() {
        TransferPnrService service = mock(TransferPnrService.class);
        com.odeysys.portal.financial.service.PaymentModePolicy modes =
                mock(com.odeysys.portal.financial.service.PaymentModePolicy.class);
        when(modes.chargePercent(any(), anyInt(), any())).thenReturn(0.0);
        HoldBookingPortalService hold = mock(HoldBookingPortalService.class);
        when(hold.agent(any())).thenReturn(new com.odeysys.common.flight.model.BookingAgent(8, "AGN2", null, "BR2",
                null, "21", "22", null, null, 21, 22, null, "ODY", "node1"));
        TransferPnrPortalService portal = new TransferPnrPortalService(service, mock(SearchResponseMapper.class),
                mock(BookedPassengersService.class), modes, mock(BookingPaymentPortalService.class), hold);
        PortalSessionUser user = PortalSessionUser.builder().userId(8).userType(3).agencyCode("AGN2")
                .branchCode("BR2").email("agent@agn2.example").agencyCurrency("EGP").agentId("21").branchId("22")
                .transferPnr(true).build();
        TransferPnrService.Caller caller = new TransferPnrService.Caller(8, 3, "AGN2", "BR2", true);
        when(service.pay(eq(caller), any(), any(), any(), eq("TTOK"), any(), any(), any(), any())).thenReturn(
                new PayAfterHoldService.Paid("ORD", "REF1", "ODY-TR2", null));

        var response = portal.pay(user, caller, " TTOK ", new com.odeysys.portal.transferpnr.dto.PayTransferRequest(
                new com.odeysys.portal.booking.dto.BookAndPayRequest.PaymentChoice(2, 0.0), null, null), "sess");

        assertThat(response.orderId()).isEqualTo("ORD");
        org.mockito.ArgumentCaptor<TransferPnrRepository.NewOwner> owner =
                org.mockito.ArgumentCaptor.forClass(TransferPnrRepository.NewOwner.class);
        org.mockito.ArgumentCaptor<com.odeysys.common.bookingpayment.model.Payer> payer =
                org.mockito.ArgumentCaptor.forClass(com.odeysys.common.bookingpayment.model.Payer.class);
        org.mockito.Mockito.verify(service).pay(eq(caller), owner.capture(), any(), payer.capture(), eq("TTOK"),
                eq(com.odeysys.common.bookingpayment.model.PaymentMode.WALLET), any(), any(), any());
        assertThat(owner.getValue()).isEqualTo(new TransferPnrRepository.NewOwner("AGN2", "BR2", 8,
                "agent@agn2.example", "EGP"));
        assertThat(payer.getValue().userId()).isEqualTo(8);
        assertThat(payer.getValue().currency()).isEqualTo("EGP");
    }

    @Test
    void aPaymentWithoutTokenOrMethodIsRefused() {
        TransferPnrService service = mock(TransferPnrService.class);
        TransferPnrPortalService portal = new TransferPnrPortalService(service, mock(SearchResponseMapper.class),
                mock(BookedPassengersService.class), mock(com.odeysys.portal.financial.service.PaymentModePolicy.class),
                mock(BookingPaymentPortalService.class), mock(HoldBookingPortalService.class));
        TransferPnrService.Caller caller = new TransferPnrService.Caller(8, 3, "AGN2", "BR2", true);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> portal.pay(USER, caller, null,
                new com.odeysys.portal.transferpnr.dto.PayTransferRequest(null, null, null), "s"))
                .isInstanceOfSatisfying(com.odeysys.common.error.legacy.LegacyErrorModelException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(400));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> portal.pay(USER, caller, "T", null, "s"))
                .isInstanceOf(com.odeysys.common.error.legacy.LegacyErrorModelException.class);
        org.mockito.Mockito.verifyNoInteractions(service);
    }
}
