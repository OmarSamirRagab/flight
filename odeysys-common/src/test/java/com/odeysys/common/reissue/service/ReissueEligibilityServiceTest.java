package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.flight.service.QuoteSigner;
import com.odeysys.common.reissue.ReissueFixtures;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.ReissueServer;
import com.odeysys.common.reissue.ReissueServer.Reply;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.dto.ReissueEligibilityResponse;
import com.odeysys.common.reissue.model.ReissueBooking;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Eligibility against a local core-services stand-in; no supplier is called. */
class ReissueEligibilityServiceTest {

    static final JsonMapper JSON = JsonMapper.builder().disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();

    private final ReissueGuards guards = mock(ReissueGuards.class);
    private final ReissueSearchMetadata metadata =
            new ReissueSearchMetadata(new QuoteSigner("test-secret", Duration.ofMinutes(20)), JSON);
    private final ReissueEligibilityService service =
            new ReissueEligibilityService(guards, new CoreServiceReissueClient(JSON), metadata);
    private ReissueServer server;
    private ReissueBooking booking;

    @BeforeEach
    void start() throws IOException {
        server = new ReissueServer();
        use(ReissueFixtures.booking("TravelportNdc"), true);
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private void use(ReissueBooking value, boolean capable) {
        booking = value;
        when(guards.guard(REF, ReissueFixtures.actor()))
                .thenReturn(new ReissueGuards.Context(ReissueFixtures.actor(), booking, capable));
        when(guards.account(booking)).thenReturn(Optional.of(ReissueFixtures.account("TravelportNdc", server.url())));
    }

    @Test
    void aChangeableTicketListsJourneysAndPassengersAndSignsTheSearchContext() {
        server.replies.put(CoreServiceReissueClient.ELIGIBILITY_PATH, new Reply(200,
                "{\"isChangeable\":true,\"isAllSegmentsRequired\":true,\"responseId\":\"R-1\"}"));

        ReissueEligibilityResponse response = service.eligibility(REF, ReissueFixtures.actor());

        assertThat(server.requests).containsExactly(CoreServiceReissueClient.ELIGIBILITY_PATH
                + " {\"supplier\":\"TRAVELPORT_NDC\",\"credential\":\"EG\",\"pnr\":\"PNR1\",\"passengerLastName\":"
                + "\"Hassan\",\"bookingToken\":\"TOKEN-1\"}");
        assertThat(server.apiKeys).containsExactly("k");
        String json = JSON.writeValueAsString(response);
        assertThat(json).startsWith("{\"offerReissuable\":true,\"tripType\":2,\"journeysDetails\":"
                + "{\"allJourneysRequired\":true,\"journeys\":[{\"sequence\":1,\"origin\":\"CAI\",\"destination\":"
                + "\"DXB\",\"cabinClass\":1,\"date\":\"05-03-2027\"},{\"sequence\":2,\"origin\":\"DXB\","
                + "\"destination\":\"CAI\",\"cabinClass\":1,\"date\":\"09-03-2027\"}]},\"passengersDetails\":"
                + "{\"allPassengersRequired\":true,\"passengers\":[{\"sequence\":1,\"fullName\":\"Ali Hassan\","
                + "\"type\":0,\"reissuable\":true,\"ticketNumber\":\"0771234567890\"},{\"sequence\":2,"
                + "\"fullName\":\"Baby Hassan\",\"type\":2,\"reissuable\":true,\"ticketNumber\":\"0771234567891\","
                + "\"assignedTo\":1}]},\"metadata\":\"");
        ReissueSearchMetadata.Context context = metadata.read(response.metadata(), REF).orElseThrow();
        assertThat(context.allJourneysRequired()).isTrue();
        assertThat(context.allPassengersRequired()).isTrue();
        assertThat(context.responseId()).isEqualTo("R-1");
        assertThat(metadata.read(response.metadata(), "OTHER")).isEmpty();
    }

    @Test
    void theSuppliersRefusalIsAReasonNotAnError() {
        server.replies.put(CoreServiceReissueClient.ELIGIBILITY_PATH, new Reply(422,
                "{\"errorCode\":\"SUPPLIER_REJECTED_EXCHANGE\",\"errorMessage\":\"Ticket is not changeable\"}"));
        assertThat(JSON.writeValueAsString(service.eligibility(REF, ReissueFixtures.actor())))
                .isEqualTo("{\"offerReissuable\":false,\"reason\":\"Ticket is not changeable\"}");

        server.replies.put(CoreServiceReissueClient.ELIGIBILITY_PATH, new Reply(200, "{\"isChangeable\":false}"));
        assertThat(service.eligibility(REF, ReissueFixtures.actor()).reason())
                .isEqualTo(ReissueMessages.SUPPLIER_SAYS_NOT_ELIGIBLE);
    }

    @Test
    void anyOtherFailureIsA409WithLegacysText() {
        server.replies.put(CoreServiceReissueClient.ELIGIBILITY_PATH, new Reply(404,
                "{\"errorCode\":\"BOOKING_NOT_FOUND\",\"errorMessage\":\"PNR1 unknown\"}"));
        assertThatThrownBy(() -> service.eligibility(REF, ReissueFixtures.actor()))
                .isInstanceOf(ConflictException.class).hasMessage(ReissueMessages.CORE_GENERIC_ERROR);
    }

    @Test
    void whatCannotBeAskedIsNotReissuableWithoutACall() {
        use(ReissueFixtures.booking("AJet"), false);
        assertThat(service.eligibility(REF, ReissueFixtures.actor()).reason())
                .isEqualTo(ReissueMessages.NOT_SUPPORTED_FOR_SUPPLIER);

        ReissueBooking full = ReissueFixtures.booking("TravelportNdc");
        use(new ReissueBooking(full.book(), null, java.util.List.of(
                new SegmentRow(7, 1, "CAI", "DXB", null, "Y", 1, " NA ", "NA", null, 2)),
                full.legs(), full.passengers(), full.paxSegments(), full.invoices()), true);
        assertThat(service.eligibility(REF, ReissueFixtures.actor()).reason())
                .isEqualTo(ReissueMessages.NO_SUPPLIER_LOCATOR);

        use(ReissueFixtures.booking("TravelportNdc"), true);
        when(guards.account(booking)).thenReturn(Optional.empty());
        assertThat(service.eligibility(REF, ReissueFixtures.actor()).reason())
                .isEqualTo(ReissueMessages.NO_SUPPLIER_CREDENTIAL_FOR_ORGANISATION);

        when(guards.account(booking)).thenReturn(Optional.of(ReissueFixtures.account("TravelportNdc", "ftp://x")));
        assertThatThrownBy(() -> service.eligibility(REF, ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.CORE_NOT_CONFIGURED);
        assertThat(server.requests).isEmpty();
    }

    @Test
    void segmentsThatDisagreeOnTheLocatorFallBackToTheAirlinePnr() {
        ReissueBooking mixed = new ReissueBooking(booking.book(), null,
                java.util.List.of(ReissueFixtures.segment(1, "CAI", "DXB", "AAA"),
                        ReissueFixtures.segment(2, "DXB", "CAI", "BBB")),
                booking.legs(), booking.passengers(), booking.paxSegments(), booking.invoices());
        assertThat(mixed.supplierLocator()).isEqualTo("AIRPNR");
        assertThat(mixed.bookingToken()).isNull();
    }
}
