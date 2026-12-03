package com.odeysys.common.flight.repository;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BlackoutFlightRepositoryTest {

    @Test
    void flightNumberListsSplitLikeLegacy() {
        assertThat(BlackoutFlightRepository.flightNumbers(" 910, 911 ,,912")).containsExactly("910", "911", "912");
        assertThat(BlackoutFlightRepository.flightNumbers(" 910")).containsExactly(" 910"); // single value: not trimmed
        assertThat(BlackoutFlightRepository.flightNumbers("")).isEmpty();
    }
}
