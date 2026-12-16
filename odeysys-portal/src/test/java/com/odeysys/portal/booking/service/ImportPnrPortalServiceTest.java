package com.odeysys.portal.booking.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.SearchPnrRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImportPnrPortalServiceTest {

    private static final PortalSessionUser USER = PortalSessionUser.builder().userId(7).agencyCode("AGN1")
            .agentId("11").branchId("12").importPnr(true).build();
    private static final PortalSessionUser NOT_ALLOWED = PortalSessionUser.builder().userId(7).agencyCode("AGN1")
            .agentId("11").branchId("12").build();

    private SupplierAccountRepository accounts;
    private ImportPnrPortalService service;

    @BeforeEach
    void setUp() {
        accounts = mock(SupplierAccountRepository.class);
        service = new ImportPnrPortalService(accounts);
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(new SupplierAccount(3, "Sabre", 1, 55, "PCC55",
                "EGP", 0, 1000, 1000, Map.of(), 1)));
    }

    @Test
    void anAgencyWithoutImportPnrIsRefused() {
        assertThatThrownBy(() -> service.search(NOT_ALLOWED, new SearchPnrRequest("ABC123", 55)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        assertThatThrownBy(() -> service.withToken(NOT_ALLOWED, "T"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        verify(accounts, never()).findSearchAccounts(anyInt(), anyInt());
    }

    @Test
    void aPnrAndAPccAreRequired() {
        assertThatThrownBy(() -> service.search(USER, null)).isInstanceOf(BadRequestException.class)
                .hasMessage(ImportPnrPortalService.MSG_PNR_REQUIRED);
        assertThatThrownBy(() -> service.search(USER, new SearchPnrRequest("ABC123", null)))
                .isInstanceOf(BadRequestException.class).hasMessage(ImportPnrPortalService.MSG_PCC_REQUIRED);
    }

    @Test
    void aPccOfAnotherAgencyIsRefused() {
        assertThatThrownBy(() -> service.search(USER, new SearchPnrRequest("ABC123", 99)))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo(ImportPnrPortalService.MSG_PCC_NOT_SUPPORTED);
                });
    }

    @Test
    void theSearchNamesTheSupplierThatCannotImportYet() {
        assertThatThrownBy(() -> service.search(USER, new SearchPnrRequest("ABC123", 55)))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo("Import PNR is not available for Sabre yet.");
                });
    }

    @Test
    void noTokenCanBePricedOrPaid() {
        assertThatThrownBy(() -> service.withToken(USER, " "))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> service.withToken(USER, "T"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(410));
    }
}
