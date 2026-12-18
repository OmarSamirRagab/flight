package com.odeysys.common.quotation;

import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.quotation.serial.LegacySerialReader;
import com.odeysys.common.quotation.serial.LegacySerialReader.Obj;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The trip type and flight options of saved quotes (legacy {@code SearchMyQuotesResult}). Legacy stored them as
 * Java-serialized objects; they are read as data by {@link LegacySerialReader} (never with {@code ObjectInputStream}),
 * and a blob that cannot be read leaves that option out, as legacy did when its deserialization failed.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SavedQuoteFlights {

    private static final int FLIGHT = 0;

    private final JdbcClient jdbc;
    private final SavedOfferMapper offerMapper;

    /** The two option blobs of one product row (one of them is set). */
    public record ProductBlobs(byte[] flightOption, byte[] roundTripOption) {
    }

    /** {@code tripType} "" when unknown; {@code offers} empty when none can be read. */
    public record Flights(String tripType, List<OffersResponse> offers) {
    }

    /** Product blobs by quotation id, in product order. */
    public Map<String, List<ProductBlobs>> findProducts(Collection<String> quotationIds) {
        Map<String, List<ProductBlobs>> result = new LinkedHashMap<>();
        if (quotationIds.isEmpty()) {
            return result;
        }
        String marks = String.join(",", quotationIds.stream().map(id -> "?").toList());
        jdbc.sql("SELECT QUOTATION_ID, FLIGHTOPTION, ROUNDTRIP_FLIGHTOPTION FROM TT_TS_QUOTATION_PRODUCTS"
                        + " WHERE QUOTATION_ID IN (" + marks + ") ORDER BY QUOTATION_ID, PRODUCT_SEQ")
                .params(new ArrayList<>(quotationIds))
                .query(rs -> {
                    result.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                            .add(new ProductBlobs(rs.getBytes(2), rs.getBytes(3)));
                });
        return result;
    }

    /** @param products the quote's entry of {@link #findProducts}; null for none */
    public Flights read(String quotationId, int quotationType, byte[] flightWidget, List<ProductBlobs> products) {
        String tripType = "";
        SavedOfferMapper.PaxCounts pax = new SavedOfferMapper.PaxCounts(0, 0, 0);
        Obj widget = quotationType == FLIGHT ? read(flightWidget, quotationId, "FLIGHT_WIDGET") : null;
        if (widget != null && widget.get("tripType") != null) {
            tripType = widget.get("tripType").toString();
            pax = new SavedOfferMapper.PaxCounts(count(widget, "noOfAdults"), count(widget, "noOfChilds"),
                    count(widget, "noOfInfants"));
        }
        boolean roundTrip = "RoundTrip".equalsIgnoreCase(tripType);
        List<Obj> options = new ArrayList<>();
        for (ProductBlobs product : products == null ? List.<ProductBlobs>of() : products) {
            // Legacy: the one-way blob when present, else the round-trip one; each list takes only its own kind.
            if (product.flightOption() != null) {
                Obj option = read(product.flightOption(), quotationId, "FLIGHTOPTION");
                if (!roundTrip && option != null) {
                    options.add(option);
                }
            } else if (product.roundTripOption() != null) {
                Obj option = read(product.roundTripOption(), quotationId, "ROUNDTRIP_FLIGHTOPTION");
                if (roundTrip && option != null) {
                    options.add(option);
                }
            }
        }
        if (options.isEmpty()) {
            return new Flights(tripType, List.of());
        }
        return new Flights(tripType, List.of(roundTrip ? offerMapper.roundTrip(options, pax)
                : offerMapper.oneWay(options, tripType, pax)));
    }

    private static Obj read(byte[] blob, String quotationId, String column) {
        if (blob == null) {
            return null;
        }
        try {
            return LegacySerialReader.read(blob) instanceof Obj obj ? obj : null;
        } catch (LegacySerialReader.UnreadableException e) {
            log.warn("[SavedQuoteFlights][read] quote={} {} not readable: {}", quotationId, column, e.getMessage());
            return null;
        }
    }

    /** Legacy {@code Integer.valueOf} of the widget's text counts; text that is not a number counts 0. */
    private static int count(Obj widget, String name) {
        Object value = widget.get(name);
        if (value == null || value.toString().trim().isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
