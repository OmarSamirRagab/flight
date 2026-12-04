package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.repository.FlightTokenStore;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConfirmedFlightLoaderTest {

    @Test
    void missingExpiredOrForeignTokenIsGone() {
        FlightTokenStore store = mock(FlightTokenStore.class);
        when(store.find("T", "AGN1", 7)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new ConfirmedFlightLoader(store).load("T", "AGN1", 7))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(410);
                    assertThat(e.getTypeCode()).isNull();
                    assertThat(e.getMessage()).isEqualTo("Sorry, the selected flight is no longer available for booking.");
                });
    }
}
