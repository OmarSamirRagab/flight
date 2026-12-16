package com.odeysys.portal.topup.service;

import com.odeysys.common.config.WebProperties;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.PortalProperties;
import com.odeysys.portal.file.service.AttachmentStore;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.portal.financial.enums.PaymentErrorCode;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.portal.topup.client.FawryClient;
import com.odeysys.portal.topup.client.MpgsClient;
import com.odeysys.portal.topup.client.PaymentGatewayProperties;
import com.odeysys.portal.topup.dto.CardRequest;
import com.odeysys.portal.topup.model.StoredTopUp;
import com.odeysys.portal.topup.model.TopUp;
import com.odeysys.portal.topup.repository.TopUpPaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The money rules of card top-ups. */
class TopUpPaymentServiceTest {

    private final TopUpLedger ledger = mock(TopUpLedger.class);
    private final MpgsClient mpgs = mock(MpgsClient.class);
    private final TopUpPaymentRepository repository = mock(TopUpPaymentRepository.class);
    private final PaymentGatewayProperties.MpgsAccount account =
            new PaymentGatewayProperties.MpgsAccount("https://gw/session", "https://gw/order/{orderId}",
                    "https://gw/order/{orderId}/transaction/{transactionId}", "M1", "Shop", "u", "p", 1000);
    private final PaymentModePolicy paymentModes = mock(PaymentModePolicy.class);
    private TopUpPaymentService service;

    private final PortalSessionUser user = PortalSessionUser.builder().userId(7).agencyCode("AG1")
            .agencyCurrency("EGP").email("a@b.c").products(List.of()).build();
    private final TopUp topUp = new TopUp(1, "ORD1", 2, "REF-TOP-F1", 3, "REF-TR1", 1000, 25, "EGP");

    @BeforeEach
    void setUp() {
        service = new TopUpPaymentService(ledger, mock(AttachmentStore.class), mpgs, mock(FawryClient.class),
                mock(PaymentGatewayProperties.class), mock(MailService.class), repository, mock(SystemSettingService.class),
                new PortalProperties("https://portal.example", "https://assets", null, null),
                new WebProperties(List.of("https://portal.example"), "X-Correlation-Id"), paymentModes);
        when(mpgs.account(anyString(), anyString())).thenReturn(Optional.of(account));
    }

    @Test
    void chargesTheCurrentPercentAndKeepsItOnTheTransaction() {
        when(paymentModes.chargePercent(user, 14, 2.5)).thenReturn(2.5);
        when(ledger.start(any(), anyDouble(), anyDouble(), any(), anyInt(), any(), any(), any(), any())).thenReturn(topUp);
        when(mpgs.createSession(any(), anyBoolean(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new MpgsClient.Session(true, "S1", "IND", "{}"));

        service.startCard(user, TopUpPaymentService.BANQUE_MISR,
                new CardRequest("EGP", 1000.0, 2.5, null, null), "J");

        verify(ledger).start(eq(user), eq(1000.0), eq(25.0), eq(2.5), eq(14), any(), any(), any(), eq("J"));
    }

    @Test
    void aChangedBankChargeStartsNoPayment() {
        when(paymentModes.chargePercent(user, 14, -99.0))
                .thenThrow(new ConflictException(PaymentErrorCode.BANK_CHARGE_CHANGED, "changed"));

        assertThatThrownBy(() -> service.startCard(user, TopUpPaymentService.BANQUE_MISR,
                new CardRequest("EGP", 1000.0, -99.0, null, null), "J")).isInstanceOf(ConflictException.class);

        verify(ledger, never()).start(any(), anyDouble(), anyDouble(), any(), anyInt(), any(), any(), any(), any());
        verify(mpgs, never()).createSession(any(), anyBoolean(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void wrongProofDoesNotCapture() {
        when(ledger.findByTransactionId("AG1", "REF-TR1"))
                .thenReturn(Optional.of(new StoredTopUp(topUp, 14, TopUpLedger.PAYMENT_INITIATED, "S1", "IND", 7)));

        assertThat(service.finishCard(user, 14, "REF-TR1", "WRONG")).isNull();
        verify(mpgs, never()).capture(any(), any(), any(), any());
    }

    @Test
    void anotherAgencysTransactionIsNotFound() {
        when(ledger.findByTransactionId("AG1", "REF-TR1")).thenReturn(Optional.empty());
        assertThat(service.finishCard(user, 14, "REF-TR1", "IND")).isNull();
    }

    @Test
    void alreadyCompletedPaymentIsNotCapturedTwice() {
        when(ledger.findByTransactionId("AG1", "REF-TR1"))
                .thenReturn(Optional.of(new StoredTopUp(topUp, 14, TopUpLedger.PAYMENT_SUCCESS, "S1", "IND", 7)));

        assertThat(service.finishCard(user, 14, "REF-TR1", "IND").status()).isEqualTo("Success");
        verify(mpgs, never()).capture(any(), any(), any(), any());
        verify(ledger, never()).finish(any(), any(), anyBoolean(), anyInt(), any(), any(), anyInt());
    }

    @Test
    void concurrentConfirmationLosesTheClaim() {
        when(ledger.findByTransactionId("AG1", "REF-TR1"))
                .thenReturn(Optional.of(new StoredTopUp(topUp, 14, TopUpLedger.PAYMENT_INITIATED, "S1", "IND", 7)));
        when(ledger.claim(3, TopUpLedger.PAYMENT_INITIATED, TopUpLedger.PAYMENT_AUTHORIZING)).thenReturn(false);

        assertThat(service.finishCard(user, 14, "REF-TR1", "IND")).isNull();
        verify(mpgs, never()).capture(any(), any(), any(), any());
    }

    @Test
    void capturedPaymentCompletesTheTopUp() {
        when(ledger.findByTransactionId("AG1", "REF-TR1"))
                .thenReturn(Optional.of(new StoredTopUp(topUp, 14, TopUpLedger.PAYMENT_INITIATED, "S1", "IND", 7)));
        when(ledger.claim(3, TopUpLedger.PAYMENT_INITIATED, TopUpLedger.PAYMENT_AUTHORIZING)).thenReturn(true);
        when(mpgs.capture(account, "REF-TR1", BigDecimal.valueOf(1025.0), "EGP"))
                .thenReturn(new MpgsClient.Capture(true, "{}", "{}", "R1", "A1", "CAPTURED"));

        assertThat(service.finishCard(user, 14, "REF-TR1", "IND").status()).isEqualTo("Success");
        verify(ledger).setPaymentStatus(3, TopUpLedger.PAYMENT_SUCCESS);
        verify(ledger).finish(user, topUp, true, 14, "R1", null, 0);
    }

    @Test
    void notCapturedPaymentFailsTheTopUp() {
        when(ledger.findByTransactionId("AG1", "REF-TR1"))
                .thenReturn(Optional.of(new StoredTopUp(topUp, 16, TopUpLedger.PAYMENT_INITIATED, "S1", "IND", 7)));
        when(ledger.claim(3, TopUpLedger.PAYMENT_INITIATED, TopUpLedger.PAYMENT_AUTHORIZING)).thenReturn(true);
        when(mpgs.capture(any(), any(), any(), any()))
                .thenReturn(new MpgsClient.Capture(false, "{}", null, null, null, "AUTHORIZED"));

        assertThat(service.finishCard(user, 16, "REF-TR1", "IND").status()).isEqualTo("Failed");
        verify(ledger).setPaymentStatus(3, TopUpLedger.PAYMENT_FAILED);
        verify(ledger).finish(user, topUp, false, 16, null, null, 0);
    }
}
