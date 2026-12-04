package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.repository.FlightTokenStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Loads the confirmed flight of a flight token for the booking steps after fare confirmation. */
@Service
@RequiredArgsConstructor
public class ConfirmedFlightLoader {

    /** Legacy {@code Constants.ERROR_FLIGHT_NOT_AVAILABLE_MSG} of {@code FlightTokenNotFoundException}. */
    public static final String MSG_FLIGHT_NOT_AVAILABLE = "Sorry, the selected flight is no longer available for booking.";

    private final FlightTokenStore tokenStore;

    /**
     * The flight when the token exists, has not expired and belongs to this agency and user; otherwise legacy
     * {@code FlightTokenNotFoundException}: 410 {@code ErrorModel} (a foreign token answers the same, so it is not
     * revealed that it exists).
     */
    public ConfirmedFlight load(String token, String agencyCode, int userId) {
        return tokenStore.find(token, agencyCode, userId).orElseThrow(ConfirmedFlightLoader::gone);
    }

    public static LegacyErrorModelException gone() {
        return new LegacyErrorModelException(410, MSG_FLIGHT_NOT_AVAILABLE);
    }
}
