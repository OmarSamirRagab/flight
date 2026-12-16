package com.odeysys.common.bookingdetails.service;

import java.util.Set;

/**
 * What a supplier allows after booking, by its exact (case-sensitive) database name. Extracted on 2026-12-16 from legacy
 * {@code SupplierSettingEnum}, {@code SuppliersContainer} and the {@code ndcsuppliers/*.buildSupplierSettings()}
 * classes, whose flags legacy combines with OR.
 */
public final class SupplierAfterSales {

    private static final Set<String> PARTIAL_REFUND = Set.of("Sabre",
            "AegeanNdc", "AegeanKSA", "AegeanUSA", "AegeanKWI",
            "AJet", "AJetUSA", "AJetUAE", "AJetKSA", "AJetKWI");

    private static final Set<String> FULL_REFUND = Set.of("Sabre", "NDCsbr", "TravelportNdc",
            "AirSMCairo", "AirSMCairoUSA", "AirSMCairoUAE", "AirSMCairoKSA", "AirCairoKWI",
            "EgyptAirEgy", "EgyptAirUAE", "EgyptAirKSA", "EgyptAirUSA", "EgyptAirKWI",
            "GulfAirEgy", "GulfAirUAE", "GulfAirKSA", "GulfAirUSA", "GulfAirKWI",
            "AegeanNdc", "AegeanKSA", "AegeanUSA", "AegeanKWI",
            "AJet", "AJetUSA", "AJetUAE", "AJetKSA", "AJetKWI",
            "TurkishAirlines", "TurkishAirlinesUAE", "TurkishAirlinesKSA", "TurkishAirlinesUSA",
            "TurkishAirlinesKWI",
            "RiyadhAirEGY", "RiyadhAirKSA", "RiyadhAirUAE", "RiyadhAirUSA", "RiyadhAirKWI",
            "EthiopianEGY", "EthiopianUAE", "EthiopianKSA", "EthiopianUSA");

    private static final Set<String> CANCEL_BOOK_AND_HOLD = Set.of("ElJaziraNdc", "NDCGal", "BlueAirline",
            "TravelportNdc",
            "IndgoNDC", "IndigoKSA", "IndigoUAE", "IndigoUSA", "IndigoKWI",
            "AegeanNdc", "AegeanKSA", "AegeanUSA", "AegeanKWI", "AegeanUAE",
            "AJet", "AJetUSA", "AJetUAE", "AJetKSA", "AJetKWI",
            "AirSMCairo", "AirSMCairoUSA", "AirSMCairoUAE", "AirSMCairoKSA", "AirCairoKWI",
            "EgyptAirEgy", "EgyptAirUAE", "EgyptAirKSA", "EgyptAirUSA", "EgyptAirKWI",
            "EmiratesNdc", "EmiratesKSA", "EmiratesUAE", "EmiratesUSA", "EmiratesKWI",
            "TurkishAirlines", "TurkishAirlinesUAE", "TurkishAirlinesKSA", "TurkishAirlinesUSA",
            "TurkishAirlinesKWI",
            "RiyadhAirEGY", "RiyadhAirKSA", "RiyadhAirUAE", "RiyadhAirUSA", "RiyadhAirKWI",
            "OmanAirNdc", "OmanAirKSA", "OmanAirUAE", "OmanAirUSA", "OmanAirKWI",
            "GulfAirEgy", "GulfAirUAE", "GulfAirKSA", "GulfAirUSA", "GulfAirKWI",
            "Bangla", "USBanglaUAE", "USBanglaEGY", "USBanglaKSA", "USBanglaUSA", "USBanglaKWI",
            "Tarco", "TarcoUAE", "TarcoEGY", "TarcoKSA", "TarcoUSA", "TarcoKWI");

    private static final Set<String> TICKET_VOID = Set.of("NDCsbr", "TravelportNdc",
            "AmadeusNDC", "AmadeusUAENDC", "AmadeusKSANDC",
            "AegeanNdc", "AegeanKSA", "AegeanUSA", "AegeanKWI", "AegeanUAE",
            "AJet", "AJetUSA", "AJetUAE", "AJetKSA", "AJetKWI",
            "EgyptAirEgy", "EgyptAirUAE", "EgyptAirKSA", "EgyptAirUSA", "EgyptAirKWI",
            "RiyadhAirEGY", "RiyadhAirKSA", "RiyadhAirUAE", "RiyadhAirUSA", "RiyadhAirKWI",
            "OmanAirNdc", "OmanAirKSA", "OmanAirUAE", "OmanAirUSA", "OmanAirKWI",
            "GulfAirEgy", "GulfAirUAE", "GulfAirKSA", "GulfAirUSA", "GulfAirKWI",
            "EthiopianEGY", "EthiopianUAE", "EthiopianKSA", "EthiopianUSA");

    /** Legacy tests the name inside "Amadeus_Galileo_Sabre_NDCsbr" and against AirBlue, leaving out NDC names. */
    private static final Set<String> RELEASE_PNR = Set.of("Amadeus", "Galileo", "Sabre", "AirBlue", "AirBlueKSA");

    private SupplierAfterSales() {
    }

    public static boolean partialRefund(String supplier) {
        return supplier != null && PARTIAL_REFUND.contains(supplier);
    }

    static boolean fullRefund(String supplier) {
        return supplier != null && FULL_REFUND.contains(supplier);
    }

    static boolean cancelBookAndHold(String supplier) {
        return supplier != null && CANCEL_BOOK_AND_HOLD.contains(supplier);
    }

    static boolean ticketVoid(String supplier) {
        return supplier != null && TICKET_VOID.contains(supplier);
    }

    static boolean releasePnr(String supplier) {
        return supplier != null && RELEASE_PNR.contains(supplier);
    }
}
