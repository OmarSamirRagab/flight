package com.odeysys.common.reissue.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The suppliers legacy auto reissues ({@code SupplierSettingsSingleton.isAutoReissueActionAllowed}, matched by exact
 * name) and their core-services provider ({@code CoreServicesProviderMapper}). Every one of them goes through
 * core-services, which this app calls directly; any other supplier gets "not supported".
 */
public final class ReissueSuppliers {

    private static final Map<String, String> PROVIDERS = providers();

    private ReissueSuppliers() {
    }

    private static Map<String, String> providers() {
        Map<String, String> providers = new HashMap<>(Map.of("Galileo", "TRAVELPORT_GDS", "Sabre", "SABRE_ATPCO",
                "TravelportNdc", "TRAVELPORT_NDC"));
        List.of("EgyptAirEgy", "EgyptAirUAE", "EgyptAirKSA", "EgyptAirUSA", "EgyptAirKWI")
                .forEach(s -> providers.put(s, "TPC_EGYPTAIR"));
        List.of("RiyadhAirEGY", "RiyadhAirKSA", "RiyadhAirUAE", "RiyadhAirUSA", "RiyadhAirKWI")
                .forEach(s -> providers.put(s, "RIYADH_AIR"));
        return Map.copyOf(providers);
    }

    /** Legacy {@code isAutoReissueActionAllowed}: exact, case-sensitive name. */
    public static boolean autoReissueAllowed(String supplierName) {
        return supplierName != null && PROVIDERS.containsKey(supplierName);
    }

    /** The core-services {@code supplier} value; legacy matched it ignoring case and surrounding blanks. */
    public static String provider(String supplierName) {
        if (supplierName == null) {
            return null;
        }
        String name = supplierName.trim();
        return PROVIDERS.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }
}
