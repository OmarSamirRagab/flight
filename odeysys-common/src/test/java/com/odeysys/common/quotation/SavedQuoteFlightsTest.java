package com.odeysys.common.quotation;

import com.odeysys.common.quotation.SavedQuoteFlights.Flights;
import com.odeysys.common.quotation.SavedQuoteFlights.ProductBlobs;
import com.tt.odeysysportal.flight.model.FlightWidget;
import com.ws.services.flight.bean.flightsearch.FlightFare;
import com.ws.services.flight.bean.flightsearch.FlightLegs;
import com.ws.services.flight.bean.flightsearch.FlightOption;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SavedQuoteFlightsTest {

    private final SavedQuoteFlights flights = new SavedQuoteFlights(null,
            new SavedOfferMapper(JsonMapper.builder().disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build()));

    private static byte[] serialize(Object value) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        return bytes.toByteArray();
    }

    private static byte[] widget() throws Exception {
        FlightWidget widget = new FlightWidget();
        widget.tripType = "OneWay";
        widget.noOfAdults = "1";
        widget.noOfChilds = "";
        return serialize(widget);
    }

    private static byte[] option() throws Exception {
        FlightOption option = new FlightOption();
        FlightLegs leg = new FlightLegs();
        leg.depDate = "2026-08-31";
        leg.depTime = "01:15:00";
        leg.arrDate = "2026-08-31";
        leg.arrTime = "03:40:00";
        option.flightlegs.add(leg);
        option.flightFare = new FlightFare();
        option.flightFare.odeysysPrice = 100;
        option.flightFare.currency = "EGP";
        return serialize(option);
    }

    @Test
    void readsTheSavedOptions() throws Exception {
        Flights read = flights.read("Q1", 0, widget(), List.of(new ProductBlobs(option(), null)));
        assertThat(read.tripType()).isEqualTo("OneWay");
        assertThat(read.offers()).hasSize(1);
        assertThat(read.offers().getFirst().offers()).hasSize(1);
    }

    @Test
    void leavesOutWhatItCannotRead() throws Exception {
        assertThat(flights.read("Q2", 0, new byte[]{1, 2, 3},
                List.of(new ProductBlobs(new byte[]{(byte) 0xAC, (byte) 0xED, 0, 5, 0x73}, null))))
                .isEqualTo(new Flights("", List.of()));
        assertThat(flights.read("Q3", 0, widget(), null)).isEqualTo(new Flights("OneWay", List.of()));
        assertThat(flights.read("Q4", 1, widget(), List.of()).tripType()).as("a hotel quote").isEmpty();
    }
}
