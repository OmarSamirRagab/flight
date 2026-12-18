package com.odeysys.common.quotation;

import com.odeysys.common.flight.offer.OfferType;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.offer.PassengerFareBreakdown;
import com.odeysys.common.flight.offer.SegmentType;
import com.odeysys.common.flight.offer.TaxType;
import com.odeysys.common.quotation.serial.LegacySerialReader;
import com.odeysys.common.quotation.serial.LegacySerialReader.Obj;
import com.ws.services.flight.bean.flightsearch.FlightFare;
import com.ws.services.flight.bean.flightsearch.FlightLegs;
import com.ws.services.flight.bean.flightsearch.FlightOption;
import com.ws.services.flight.bean.flightsearch.OfferProperties;
import com.ws.services.flight.bean.flightsearch.RoundTripFlightOption;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SavedOfferMapperTest {

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private final SavedOfferMapper mapper = new SavedOfferMapper(jsonMapper);

    private static Obj read(Object legacy) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(legacy);
        }
        return (Obj) LegacySerialReader.read(bytes.toByteArray());
    }

    private static FlightLegs leg(String from, String to, String depTime, String arrTime) {
        FlightLegs leg = new FlightLegs();
        leg.origin = from;
        leg.originName = from + " Intl";
        leg.originCityName = from + " City";
        leg.destination = to;
        leg.depDate = "2026-08-31";
        leg.depTime = depTime;
        leg.arrDate = "2026-08-31";
        leg.arrTime = arrTime;
        leg.journeyDuration = "2h 25m";
        leg.carrier = "XY";
        leg.carrierName = "FLYNAS";
        leg.flightNumber = "568";
        leg.operatedByAirline = "XY";
        leg.cabinClass = "ECONOMY";
        leg.bookingClass = "E4";
        leg.classOfService = "Light";
        return leg;
    }

    private static FlightOption option() {
        FlightOption option = new FlightOption();
        option.origin = "CAI";
        option.destination = "RUH";
        option.platingCarrier = "XY";
        option.serviceVendor = "FlyNasKSA";
        option.supplierCurrency = "SAR";
        option.adultHandBaggage = "";
        option.adultCheckinBaggage = "20 Kg";
        option.flightlegs.add(leg("CAI", "JED", "01:15:00", "03:40:00"));
        option.flightlegs.add(leg("JED", "RUH", "05:00:00", "06:30:00"));
        option.offerProperties = new OfferProperties();
        option.ndcRulesAndPenalties = new java.util.ArrayList<>(List.of("rules"));
        FlightFare fare = new FlightFare();
        fare.cabinClass = "ECONOMY";
        fare.currency = "EGP";
        fare.refundableInfo = "flynas KSA";
        fare.fareBrand = "Light";
        fare.changePanelty = "Not Permitted";
        fare.cancelPanelty = "250 SAR";
        fare.totalTax = 2026.98;
        fare.totalBaseFare = 1048.5;
        fare.markupPrice = 100;
        fare.discountPrice = 200;
        fare.serviceChargePrice = 200;
        fare.odeysysPrice = 3375.49;
        fare.agencyMarkup = 10;
        fare.adultTax = 2026.98;
        fare.adultBaseFare = 1048.5;
        fare.adultMarkupPrice = 100;
        fare.adultDiscountPrice = 200;
        fare.adultServiceChargePrice = 200;
        option.flightFare = fare;
        return option;
    }

    @Test
    void oneWayOptionInTheLegacySearchShape() throws Exception {
        OffersResponse response = mapper.oneWay(List.of(read(option())), "OneWay",
                new SavedOfferMapper.PaxCounts(1, 0, 0));

        assertThat(response.tripType()).isEqualTo("OneWay");
        assertThat(response.segments()).hasSize(2);
        assertThat(response.journeys()).hasSize(1);
        assertThat(response.journeys().values().iterator().next().numberOfStops()).isEqualTo(1);
        SegmentType segment = response.segments().values().iterator().next();
        assertThat(segment.departureDateTime()).isEqualTo("2026-08-31T01:15:00");
        assertThat(segment.flightTimeInMinutes()).isEqualTo(145);
        assertThat(segment.marketingCarrier().flightNumber()).isEqualTo("568");

        OfferType offer = response.offers().values().iterator().next();
        // selling 3375.49 + agency markup 10 - discount 200, up to a whole unit
        assertThat(offer.priceDetails().totalOfferAmount().amount()).isEqualByComparingTo("3186");
        assertThat(offer.priceDetails().totalBaseAmount().amount()).isEqualTo(new BigDecimal("1158.50"));
        assertThat(offer.priceDetails().totalWithDiscountAmount().amount()).isEqualTo(new BigDecimal("2985.48"));
        assertThat(offer.properties().supplierName()).isEqualTo("FlyNasKSA");
        assertThat(offer.properties().refundable()).isTrue();
        assertThat(offer.properties().supplierType()).isEqualTo(2);

        PassengerFareBreakdown adult = offer.passengerFareBreakdowns().iterator().next();
        assertThat(adult.typeCode()).isEqualTo("ADT");
        assertThat(adult.totalBaseAmount().amount()).isEqualTo(new BigDecimal("1158.50"));
        assertThat(adult.changeFees()).isEqualTo(new TaxType("ChangeFee%",
                new com.odeysys.common.flight.offer.Money(BigDecimal.valueOf(100.0), "")));
        assertThat(adult.cancelFees().code()).isEqualTo("CancelFee");
        assertThat(adult.cancelFees().amount().currency()).isEqualTo("SAR");
        assertThat(adult.segmentDetails()).hasSize(2);
        String baggageId = adult.segmentDetails().iterator().next().baggageDetailsReferenceId();
        assertThat(response.baggageDetails().get(baggageId).carryOnBaggage()).isNull();
        assertThat(response.baggageDetails().get(baggageId).checkInBaggage()).isEqualTo("20 Kg");
        assertThat(response.priceClasses().values().iterator().next().rulesAndPenalties()).containsExactly("rules");

        String json = jsonMapper.writeValueAsString(response);
        assertThat(json).doesNotContain("metadata");
    }

    @Test
    void optionsWithNoPriceOrBrokenConnectionsAreLeftOut() throws Exception {
        FlightOption free = option();
        free.flightFare.odeysysPrice = 0;
        free.flightFare.discountPrice = 10;
        FlightOption overlapping = option();
        overlapping.flightlegs.get(1).depTime = "02:00:00";

        OffersResponse response = mapper.oneWay(List.of(read(free), read(overlapping)), "OneWay",
                new SavedOfferMapper.PaxCounts(1, 0, 0));

        assertThat(response.offers()).isEmpty();
    }

    @Test
    void roundTripUsesTheOptionTotalsAndBothJourneys() throws Exception {
        RoundTripFlightOption roundTrip = new RoundTripFlightOption();
        roundTrip.onwardFlightOption = option();
        FlightOption back = option();
        back.flightlegs.removeLast();
        back.origin = "JED";
        back.destination = "CAI";
        roundTrip.returnFlightOption = back;
        roundTrip.odeysysPrice = 5000;
        roundTrip.totalBaseFare = 3000;
        roundTrip.adultBaseFare = 3000;
        roundTrip.adultFee = 5;

        OffersResponse response = mapper.roundTrip(List.of(read(roundTrip)), new SavedOfferMapper.PaxCounts(1, 0, 0));

        OfferType offer = response.offers().values().iterator().next();
        assertThat(offer.journeyReferenceIds()).hasSize(2);
        assertThat(offer.priceDetails().totalOfferAmount().amount()).isEqualByComparingTo("5010");
        PassengerFareBreakdown adult = offer.passengerFareBreakdowns().iterator().next();
        assertThat(adult.totalTaxesAndFeesAmount().amount()).isEqualTo(new BigDecimal("5.00"));
        assertThat(adult.segmentDetails()).hasSize(3);
        assertThat(response.tripType()).isEqualTo("RoundTrip");
    }

    @Test
    void legacyPenaltyTexts() {
        assertThat(SavedOfferMapper.penalty("Cancellation Permitted", "CancelFee", "SAR").code())
                .isEqualTo("CancelFee%");
        assertThat(SavedOfferMapper.penalty("25 Percentage", "CancelFee", "SAR").amount().amount())
                .isEqualTo(BigDecimal.valueOf(25.0));
        assertThat(SavedOfferMapper.penalty("unknown", "CancelFee", "SAR").code()).isNull();
        assertThat(SavedOfferMapper.penalty("", "CancelFee", "SAR")).isNull();
    }
}
