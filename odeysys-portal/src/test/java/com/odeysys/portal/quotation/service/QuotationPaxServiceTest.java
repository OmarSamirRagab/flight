package com.odeysys.portal.quotation.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quotation.dto.QuotationPax;
import com.odeysys.portal.quotation.repository.QuotationRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class QuotationPaxServiceTest {

    private final QuotationRepository repository = mock(QuotationRepository.class);
    private final QuotationPaxService service = new QuotationPaxService(repository);
    private final PortalSessionUser user = PortalSessionUser.builder().userId(7).agencyCode("AGN1").branchCode("BR1")
            .build();

    @Test
    void listsTravellersAsLegacyPaxDto() {
        when(repository.findActivePax("AGN1", "BR1", "ahm")).thenReturn(List.of(
                new QuotationRepository.PaxRow("Ahmed", "Ali", "a@x.com", "+20", "100", "60"),
                new QuotationRepository.PaxRow("Ahmad", null, null, null, null, null)));

        List<QuotationPax> result = service.allPassengers(user, " ahm ");

        assertThat(result).containsExactly(
                new QuotationPax("Ahmed", "Ali", List.of("a@x.com"), "+20-100", "60", false),
                new QuotationPax("Ahmad", null, java.util.Collections.singletonList(null), "null-null", null, false));
    }

    @Test
    void shortKeywordIsTheLegacyBadRequestAndSpacesCount() {
        assertThatThrownBy(() -> service.allPassengers(user, "ab"))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).isEqualTo("Name must be a minimum of 3 characters.");
                });
        assertThatThrownBy(() -> service.allPassengers(user, null)).isInstanceOf(LegacyApiException.class);

        service.allPassengers(user, "  a");
        verify(repository).findActivePax("AGN1", "BR1", null);
    }

    @Test
    void validateLooksInTheCallersBranchCaseInsensitively() {
        when(repository.paxExists("a@x.com", "ahmed", "AGN1", "BR1")).thenReturn(true);

        assertThat(service.validate(user,
                new QuotationPax(" Ahmed ", "Ali", List.of(" A@X.com"), "+20-100", null, true))).isTrue();
    }

    @Test
    void validateWithoutPhoneNumberOrEmailIsTheLegacyNotFound() {
        for (QuotationPax pax : List.of(new QuotationPax("A", "B", List.of("a@x.com"), null, null, true),
                new QuotationPax("A", "B", List.of("a@x.com"), "+20", null, true),
                new QuotationPax("A", "B", List.of(), "+20-1", null, true))) {
            assertThatThrownBy(() -> service.validate(user, pax))
                    .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(404);
                        assertThat(e.getMessage()).isEqualTo("Failed to validate passenger information");
                    });
        }
        assertThat(service.validate(user, new QuotationPax(null, "B", List.of("a@x.com"), "+20-1", null, true)))
                .isFalse();
        verifyNoInteractions(repository);
    }
}
