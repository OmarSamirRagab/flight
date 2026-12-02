# Flight supplier connectors: rewrite plan

Research of the legacy code (2026-12-02, read-only). Legacy paths: `ttesb-tt` (ESB), `common-odeysys` (CO).

## What exists today

- **Gateway.** Every supplier call goes `FlightWSService` → `ServiceResolverFactory` (reflection) → `FlightUtil`
  (7,000-line `if/else` on a service name) → `FlightConnectorFactory.getFlightConnectorObj` → one of ~60
  `FlightService` methods on a connector. That `serviceName → FlightService method` boundary is what the new
  connector port replaces.
- **NDC airlines (~120 supplier names)** do not speak NDC from odeysys: `RefactoredNDCConnector` POSTs JSON to an
  internal **NDC integration service** (`/api/FlightSearch/Search`, `/api/FlightBooking/Book`, `/api/v2/SeatMap/Seat`,
  ...) with `x-api-key`, `Client-Id`, the `Supplier` and a `CredentialsSelector` (EGY/UAE/KSA/USA/KWI). The airline
  auth and NDC versions live in that service. Country suffixes (EgyptAirUAE, FlyNasKSA, ...) only pick credentials:
  model them as **supplier + market**.
- **Reissue** goes to **core-services** (REST, `X-API-KEY`), **refund quote / cancel-and-refund** to
  **order-service** (REST) for Travelport/Sabre NDC & GDS, TPC (Air Cairo, EgyptAir, Gulf Air) and TK Connect.
- **Own code per supplier** remains only for: Amadeus (SOAP, JDOM), Sabre (SOAP), Galileo (Travelport Universal API,
  generated client), TravelFusion (XML/HTTP), and LCC direct APIs (Air Arabia family/FlyJinnah, FlyDubai, FlyEgypt,
  Jazeera legacy, Indigo/Spice Navitaire, Air India Express, AirBlue JAX-WS, SalamAir, Ethiopian, Shura, TPC).
  Several of those also exist as NDC-service names, so the direct connector may already be retired in production.
- **Supplier config:** `OrganizationService.getServiceConfigCredential` over `TT_TS_SUPPLIER*` tables, cached in the
  HTTP session (`productSupplierJson`). The legacy config model also carries card data: the new app must not.
- **Capabilities** (hold allowed, seat map, bundles, time-limit hold, ...) are hard-coded Java
  (`SupplierSettingsSingleton`), not database.
- **Search fan-out:** a new thread pool per search, one task per PCC, no overall deadline; results merged and
  de-duplicated (`filterByFlightNumber`), LCC/GDS mixed round trips dropped. Not cached on the server.
- **FlightToken:** created at fare confirmation; a signed JWT (20 min) that is also the Redis key of the
  AES-encrypted confirmed `FlightOption`. Sent in the `FlightToken` header by every later booking step.
- **Pricing** (Drools rules, agency/agent/branch markup, offers, BSP commission) is applied around the connector
  calls, on fields of `FlightFare`.

## Target design

1. **`SupplierConnector` port** with optional capabilities (`Shopping`, `Pricing`, `Ordering`, `Ticketing`,
   `Servicing`, `SeatMap`, `Ancillaries`, `PnrImport`) instead of 60 default methods.
2. **Domain model:** `Offer` + `Segment` + `FareBreakdown` (per passenger type) + an opaque, connector-owned
   `SupplierOfferState` (replaces the 95-field `FlightOption` with per-supplier blobs).
3. **Config repository** over the existing `TT_TS_SUPPLIER*` tables, read-only, no card fields, not in the session.
4. **Search orchestrator:** bounded executor or virtual threads, one global deadline, partial results.
5. **Pricing stage** outside the connectors: connectors return the supplier's raw fare.
6. **Same FlightToken contract** (JWT + encrypted Redis value, 20 min) so the frontend does not change.
7. Saved quotes store offers as JSON (legacy stored Java-serialized objects).

## Order

1. Foundations above.
2. **NDC integration service client** end to end (search → fare confirm → book/hold → pay after hold →
   void/cancel hold → retrieve; then add-pax, ancillaries, seat map, bundles): unlocks ~120 supplier names.
3. order-service (refund) and core-services (reissue) clients.
4. Sabre / Travelport NDC through the same routes; then Galileo (Travelport UAPI) and legacy Sabre.
5. Amadeus SOAP.
6. LCC direct connectors still used in production, highest volume first (check booking volumes per
   `TT_TS_FLIGHT_BOOK.SUPPLIER_NAME` first).
7. Drop: BalmerLawrie, GalileoMockConnector, legacy NDCIntegrationConnector, services_config.xml.

## Security notes from the research

- `ttesb-tt/services_config.xml` contains supplier credentials in plaintext/base64; it appears unused. Rotate them.
- Fare confirmation trusts the flight option posted by the client (the tamper check is commented out).
- `bank/confirm` can be steered to skip the payment proof check (`pgName`), and confirms are not idempotent.

## Progress

- 2026-12-02: foundations and NDC search done in `odeysys-common` `com.odeysys.common.flight`:
  `model` (FlightOffer, FlightSearchQuery, SupplierOfferState), `supplier` (SupplierAccountRepository over the
  `TT_TS_SUPPLIER*` / `TT_ORG_PCC_MAP` tables, CredentialCipher), `currency` (ExchangeRateService, global and
  per-credential), `connector` (ShoppingConnector port; `ndc` client, models, mapper, connector), `search`
  (FlightSearchService: virtual threads + deadline + concurrency limit; SearchResultFilter; OfferStore in Redis).
  Portal endpoint `POST /Booking2/flight-search/search` maps offers to the legacy response. Next: pricing stage,
  then fare confirmation (reads the offer from OfferStore, issues the FlightToken).
