# odeysys-boot

Spring Boot 4 / Java 21 rewrite of the Odeysys B2B travel platform. It replaces the legacy WARs one app at a
time, with **the same URLs, request/response JSON, session cookie and error bodies**, so the existing frontend
works unchanged. The agent portal comes first; admin follows with the same pattern.

## Modules

Package layout and rules (controller / dto / service / repository / model / enums / client per feature, all SQL in repositories): see `docs/structure.md`.

```
odeysys-boot/                    parent POM (spring-boot-starter-parent 4.0.7, Java 21)
├── odeysys-common/              shared jar: used by portal and admin
│   └── com.odeysys.common
│       ├── config/              cross-app Spring config (Jackson legacy compatibility, ...)
│       ├── error/               ApiError body, ErrorCode, AppException hierarchy, GlobalApiExceptionHandler
│       ├── json/                strict Jackson (de)serializers
│       ├── security/            session user model + session-auth building blocks shared by both apps
│       ├── web/                 servlet filters (correlation id, ...)
│       └── <domain>/            business domains: entity/, repository/, service/, dto/
│                                (e.g. user, agency, booking): logic used by portal AND admin lives here
├── odeysys-portal/              Spring Boot app, context path /odeysysportal (same as legacy WAR)
│   └── com.odeysys.portal
│       ├── PortalApplication
│       ├── config/              portal-only config (security filter chain, CORS, ...)
│       └── <feature>/           controller/, service/, dto/: one package per feature, mirroring the legacy
│                                com.tt.odeysysportal.v2.<feature> REST controllers
└── odeysys-admin/               Spring Boot app, context path /odeysysadmin (same as legacy WAR), same layout
                                 under com.odeysys.admin
```

Rules of thumb:

- **Controllers stay thin** and live in the app that serves them; anything admin will also need goes into a
  `odeysys-common` service.
- **Same wire contract as legacy.** When porting an endpoint, copy the path, HTTP method, parameter names,
  DTO field names/order and error messages exactly. `JacksonCompatibilityConfig` makes Jackson 3 behave like the
  legacy Jackson 2 (property order, dates as epoch millis, enums by name, null primitives allowed).
- **Errors:** throw an `AppException` subclass (`BadRequestException`, `NotFoundException`, ...); the global
  handler writes the legacy `ApiError` JSON. Never return error maps by hand.
- **Database:** the legacy repo still owns the schema (Flyway in `common-odeysys`). This app runs with
  `ddl-auto: validate` and no Flyway, so a wrong entity mapping fails at startup instead of corrupting data.
  Entities are found by package scan (no `hibernate.cfg.xml` registration).
- **Logging:** SLF4J (`@Slf4j`), messages prefixed `"[ClassName][methodName]"`; the correlation id is in every line.
- **No secrets in the repo.** All credentials come from environment variables (see `application.yml`).

## Build and run

Requirements: JDK 21+ and Maven 3.6.3+.

```bash
mvn clean verify                                  # build + tests
java -jar odeysys-portal/target/odeysysportal.jar # with the environment below
java -jar odeysys-admin/target/odeysysadmin.jar   # admin app (default port 8081), see "Admin app" below
java -jar odeysys-server/target/odeysysserver.jar # both in one process on one port (default 8080)
```

**Portal and admin in one server** (module `odeysys-server`, main class `com.odeysys.server.ServerApplication`): one
process and one port, `/odeysysportal` and `/odeysysadmin`, as the two legacy WARs on one WildFly. They stay two
separate Spring applications (beans, sessions, database pools) sharing only Tomcat; if one cannot start, neither stays
up. It needs the environment of both apps. Variables of the same name apply to both: `ALLOWED_ORIGINS` must list the
portal and the admin frontend, and `DB_POOL_SIZE` is per app, so the process opens up to twice that many connections.
The two apps can still run separately.

| Variable | Meaning |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | the existing MySQL database (same as the legacy portal) |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | the legacy **flight** Redis (holds the shared `locked_user:<id>` login counters) |
| `LOGIN_MAX_ATTEMPTS`, `LOGIN_LOCK_TIME`, `LOGIN_LOCK_UNIT` | the environment's legacy `odeysys.loginattemp.*` values (`LOGIN_LOCK_UNIT` is a `TimeUnit` name such as `MINUTES`) |
| `ALLOWED_ORIGINS` | comma-separated frontend origins (legacy `allowed.origins`) |
| `INSTANCE_ID` (optional) | written to `TT_AGENT_LOGIN_DETAILS.INSTANCE_ID` |

Health check: `GET /odeysysportal/actuator/health`.

Swagger UI: `GET /odeysysportal/swagger-ui.html` (OpenAPI JSON per group under `/odeysysportal/v3/api-docs/{group}`:
`1-auth`, `2-flight-booking`, `9-all`). **Off by default**; set `SWAGGER_ENABLED=true` on test/UAT (the local profile turns
it on). Log in with `POST /v2/auth/loginAction` on the Swagger page first: the browser then sends the JSESSIONID cookie
with every "Try it out"; booking steps also need the `FlightToken` header from `fare-confirmation`.

## What is ported

| Area | Status |
|---|---|
| Error bodies | `ApiError` (validation, malformed JSON, ...), legacy `ExcDto` and plain-text 403 for the login flow |
| Session auth | JSESSIONID session, `LOGGEDIN_USER`, re-check of user status and password change on every request, legacy 307 "Session has been expired" body |
| CORS | same origins, methods, headers and credentials as legacy |
| `POST /v2/auth/loginAction` | full legacy check order and messages, Redis lockout, password expiry, session rotation, login audit row |
| `GET /v2/auth/logout` | ported |
| `POST /v2/auth/otp/send`, `/verify`, `/resend` | ported (TT_USER_OTP, trusted devices, NDC Messaging). **Stricter than legacy:** only the session that passed the password can use them (legacy trusted the `userID` in the body, so the OTP alone could log a user in) |
| `GET /v2/auth/checkCredentials`, `POST /v2/auth/resetPassword`, `/resetPasswordDetails` | ported (reset links in TT_TS_FORGOT_PASSWORD_LINK, mail via NDC Messaging). Stricter: parameterised lookup, token checked before anything else, all open links closed after a reset |
| `POST /v2/auth/registerAction` | ported (TT_AGENCY_REGISTER, queued sales notification, confirmation mail) |
| `POST /v2/auth/change-password`, `/changeExpiredPasswordAction`, `GET /settings/password` | ported. Stricter: change-password only for the logged-in agent; the expired-password change only right after the login that found it expired (no plaintext password in the session) |
| Dashboard (`/v2/dashboard/*`) | userDetails, wallet (read-only), flight report, to-do list, knowledge base |
| Lookups and content | country, state, city, airline, terms, UI settings (allow-listed), ads, CMS, contact-us, file download/upload |
| Settings | agency details, website and logo, operation passcode, travel agents, airline markups (managers only for changes; own agency only) |
| Travellers and more | travellers, passenger search, financial details, payment methods, suppliers for import PNR, `/v2/agents` |
| Bookings, reports, quotes | booking status, agency booking status, search booking, reports with Excel export, quote download and reject (own agency only) |
| Top-up (`/v2/topUp/*`) | wallet details, payment methods, cash with receipt, Bank Misr and Credit Agricole (MPGS) card payments, Fawry and its callback `/update-fawry-payment-status`. **Stricter than legacy:** surcharge worked out on the server from `PAYMENT_SURCHARGE_PERCENT`, wallet audit written only after a successful payment, the bank confirmation bound to the requested transaction and done once (constant-time check), captured amount and currency checked, Fawry paid amount re-checked with Fawry before crediting |
| Flight search (`/Booking2/flight-search/*`) | `flight-airports`, `preferred-airline` (bound parameters; legacy concatenated the text into SQL), `search` and `get-upselling-flights` (branded fares; the offer is taken from the server store, not the browser) for the suppliers served by the NDC integration service (~120 supplier names). Same response shape; offers no longer carry `metadata`: the supplier state stays on the server (Redis, 20 min). Prices go through the ported pricing stage (rules from `TT_TS_RULES`, staff markup, discount offers). **On by default** (`ODEYSYS_FLIGHT_SEARCH_ENABLED=false` turns it off; the remaining filters are listed in the gaps) |
| Fare confirmation (`/v2/booking/*`) | `POST fare-confirmation` and `DELETE offer` (header `FlightToken`). Only the offer id (the one key of `offers`) and `priceDetails.onFlyMarkupAmount` are read from the body; the offer comes from the server store. NDC integration service V1 or V2 (suppliers whose legacy class allowed the ancillary flow or the seat map), confirmed offer priced like search (discount offer kept from the result), same `oldPrice`/`currentPrice` rounding and `fareStatus` as legacy, `flight` only when the price changed. Branded fares are not sent to the supplier again (as legacy). Errors: 409 `FC-001` "Sorry, the selected flight is no longer available for booking." Same switch as flight search (503 when off). **Different from legacy:** see the fare confirmation notes below |
| Passenger page (`/v2/booking/*`, header `FlightToken`) | `GET pax-details`, `GET fare-rule-check-pax`, `POST add-pax` for the NDC integration suppliers. The flight is loaded owner-checked from the token store (missing, expired or someone else's: 410 `ErrorModel` "Sorry, the selected flight is no longer available for booking."; blank token: 400 `ErrorModel` "One or more parameters are invalid or missing."); same switch as flight search (503 when off). `pax-details`: legacy JSON (`NON_EMPTY`, legacy Jackson order with `uccfTxn`/`ndcIntegration` last), flags from the supplier settings table (`flight/ndc-supplier-settings.psv`, from the legacy supplier classes and `SupplierSettingEnum`) and the confirmed offer, hold/book airline rules (`TT_TS_AIRLINE_RULES_MAP` and its branch/agency/excluded-supplier tables), documents, iqama, passenger-email setting, default contact, supplier validation. `fare-rule-check-pax`: the offer's rules-and-penalties text cut per origin-destination, no supplier call. `add-pax`: travel documents required on international trips (422 `ApiError` per missing field), NDC service V2 `AddPassengerDetails` for the V2-flow suppliers, the answer kept as the token's current offer identity (remaining lifetime kept). See the passenger page notes below |
| Fare recheck (`/v2/booking/*`, header `FlightToken`) | `POST fare-recheck-book` and `POST fare-recheck-hold`, body `{"passengers":[...]}` (the add-pax passenger, validated like add-pax: missing list 400 `ApiError` "Passenger List Cannot Be Null", malformed dates 400; not stored, as legacy). The stored confirmed offer is priced again (rules, agency markup, stored discount offer and agent on-the-fly markup kept) and stored back under the token (remaining lifetime kept); legacy `BaseFareConfirmResponseDto` (`oldPrice`, `currentPrice`, `fareStatus`, `flight` only when the price changed). Same token, 503, 400 and 410 answers as the passenger page; an offer pricing drops is 410 and the token is deleted (legacy `clearToken`). See the fare recheck notes below |
| Book and hold (`/v2/booking/*`, header `FlightToken`) | `POST save-book-and-hold`, body legacy `BookAndHoldDTO` (`passengers` as add-pax, `sendBookingConfirmationEmail`), answer `{"orderId","bookingRef"}`. Passengers validated as legacy (`PassengerValidator`, 400 `ErrorModel`), the agent's e-mail replaces the passengers' when `PAX_EMAIL_ENTRY_STATUS` is off, duplicate-booking check and trip hashes, traveller profiles, order and booking rows saved in **one** transaction at status 0, NDC integration hold V1/V2, outcome written in one transaction (on hold 3 with PNR, booking token and last ticketing date tomorrow; failed 4 with the error row and the trip hashes released), the flight token deleted. A failed hold answers 409 `ApiError` `"Booking Has been failed!"` (or `"Your booking is being processed"` with `SHOW_BOOKING_UNDER_PROCESS`) with `data {orderId, bookingRef}`, as legacy `BookingException`. See the book-and-hold notes below |
| Booking details (`GET /v2/bookingDetails2/itinerary/{orderId}`) | **Done, on by default** (`BOOKING_DETAILS_ENABLED=false` removes it): order, client, every flight booking (newest first) with journeys, flights, passengers, hold time-limit warning and issued vouchers; refunds (online requests and recorded refunds by credit note, oldest first), each passenger's refund status and cancellation charge (recorded refund, else the country's cancellation-charge rule), refund-request status, auto-reissue history (procedure `GET_AUTO_REISSUE_BOOKING_HISTORY`), read straight from the legacy tables; unknown order 409 `ErrorModel` "We couldn’t find any booking with order ID (…).", another agency's order 401 `ErrorModel`. Costing, notes, documents, `passengerInfos` (extras, baggage, EMDs), the supplier void/cancel-hold/partial-refund flags and the action buttons (view ticket, void, refund, auto reissue, release PNR) too. See the booking details notes below |
| Request notes and order lock (`POST /v2/bookingDetails2/add-notes`, `PATCH update-notes-status`, `PATCH lockUnLock`) | **Done, on by default** (same `BOOKING_DETAILS_ENABLED`). Notes queue the order for the back office; cancel and refund requests respect the airline's cancellation hours. Order and booking must belong to the caller's agency, otherwise 401 (legacy did not check). Each request is one transaction holding the order row, and a failed write is an error (legacy answered 200). Withdrawing a note twice changes nothing the second time |
| Book and pay (`/v2/booking/*`) | `POST book-and-pay` (header `FlightToken`) and `POST bank/confirm`, **on by default** (`BOOKING_PAYMENT_ENABLED=false` removes them). Wallet, Banque Misr and Credit Agricole, NDC integration suppliers only. Prices, bank charge and payment status come from the server and the bank, never from the browser. Wallet: ticket, record, then debit. Bank: verify the authorization, ticket, then capture, or release when the booking failed. An unknown supplier outcome is booking status 1, neither charged nor released, queued for staff. Differences from legacy: a refused booking never captures the card, the authorized amount is checked before ticketing, cash and unknown methods are refused with 400. Kept from legacy: with round-up on, a payment from the top-up balance debits `amount - adjustment` (`WalletService.topUpChange`). Needs columns `PG_SERVICE_CHARGE_PERCENT` and `PG_PAYMENT_STATUS` of `TT_TS_TRANSACTION`. Not ported: booking e-mails, the markup-refund PDF, extras, UCCF, virtual-card supplier payment. Not yet run against a real bank or supplier |
| Void and online refund (`/v2/bookingDetails2/*`) | `POST void-request` (`VOID_REQUEST_ENABLED`), `POST quote/ticket` and `POST cancel/refund` (`ONLINE_REFUND_ENABLED`), **on by default** (set the variable to `false` to remove them). They share the legacy Redis lock `refund:lock:<bookingRef>`, the `AUTOMATIC_REFUND_REQUESTS` rows and the wallet credit (`RefundCreditService`); a request is credited at most once. After the supplier acts, any failure leaves a status-8 request for an admin. Differences from legacy: ids of another agency get 401, an unknown supplier outcome is recorded for an admin. Not ported: GDS voids (409), refund e-mails. Writes tested on H2 only |
| Pay after hold (`/v2/bookingDetails2/fare-confirm-for-pay-after-hold`, `pay-after-hold`) | **On by default** (`PAY_AFTER_HOLD_ENABLED=false` removes it). Owner, hold status and ticketing window checked; price recomputed on the server and the quote kept 20 minutes, usable once; paid through the booking payment engine (wallet or bank), ticketed with NDC BookAfterHold. Other suppliers answer 409. A changed price is saved on the booking before payment, so a failed payment keeps it. Not yet called against the real NDC service |
| Import PNR (`/v2/booking/search-pnr`, `import-pnr-pricing`, `pay-import-pnr`) | On by default (`IMPORT_PNR_ENABLED=false` removes it), but every supplier answers 409 "not available" until **`ODEYSYS_GDS_IMPORT_ENABLED=true`**, because `pay-import-pnr` then charges the wallet or the bank and issues real tickets. Galileo, Sabre and Amadeus. The fare must be confirmed before paying; the PNR is read again before ticketing and refused when its flights, passengers, status or stored price differ; an unclear ticket answer is recorded as unknown, never charged or retried. **Not yet run against Galileo.** Not ported: BSP commission and tour code, deal codes in the price request, a separate ticketing PCC, supplier virtual cards, manual ticketing |
| Direct GDS suppliers (module `odeysys-gds`, package `com.odeysys.gds`) | All direct supplier code lives here: Galileo (time limit, release PNR, command console, import PNR) Sabre and Amadeus (time limit, release PNR, import PNR), AirBlue and AirBlueKSA (release PNR only: legacy had no AirBlue time limit, and could never ticket an imported AirBlue PNR, so import answers "not available"). Each supplier call opens and closes its own session; credentials, tokens and request XML are never logged. The other modules only know the interfaces of `com.odeysys.common.connector` (a test enforces it). To remove GDS: delete the module and its lines in the parent and portal poms |
| Quotes (`/v2/booking/myQuotes`, `/v2/quotation/*`) | `myQuotes`, `get-all-passengers`, `validate-passenger`, `GET {quotationId}` (owner-checked, 401 for another agency), `send-quotation-mail` (**on by default**, `QUOTATION_MAIL_ENABLED=false` removes it). Saved flight options are read from the legacy Java-serialized blobs by `LegacySerialReader`, as data only (no class loaded, allow-list and size limits). **Not ported:** `save-quotation`, `save-quotation-booking` (legacy needs Java-serialized blobs this app cannot write) |
| E-ticket and confirmation (`GET /v2/viewETicket/{orderId}`, `GET /v2/bookingConfirm/{orderId}`) | Read-only, own agency only (401 otherwise). Prices are hidden on the e-ticket when `EMAIL_NOTIFICATION` is 1. The Galileo hold message uses the stored `HOLD_TIME_LIMIT` |
| `POST /v2/booking/flight-details` | The flight of the pay-after-hold (or fare-confirmation) token with the booking's passengers and extras |
| Time limit, release PNR (`/v2/bookingDetails2/timeLimit`, `releasePnr`) | Galileo only, through the Travelport Universal API; other suppliers get a 409 or empty limits. Release is **off by default** (`RELEASE_PNR_ENABLED=true` registers it); an unknown outcome is written as an order note and never retried. Not yet called against Travelport |
| Document mails (`/v2/bookingDetails2/sendMailWith*`) | **Off by default** (`DOCUMENT_MAIL_ENABLED=true`). Uploaded documents and e-ticket PDFs of the agency's own order, through NDC Messaging. Financial documents are always refused, as in legacy |
| Command console (`/v2/native-command/*`) | **Off by default** (`NATIVE_COMMAND_ENABLED=true`, needs `GALILEO_NATIVE_COMMAND_URL`). Agencies with the console enabled, their assigned credentials; every entry of a line is checked against the restricted commands. Not yet called against Travelport |
| Transfer PNR (`/v2/transfer-pnr/*`) | The read-only endpoints check the agency's transfer option (401). `send`, `update-request-status` and `process-make-transfer-pnr` are **off by default** (`TRANSFER_PNR_ENABLED=true` registers them). Only held bookings of NDC integration suppliers, in the target agency's currency, can be transferred; others get a 409. Only the target can reject or pay and only the sender can cancel (legacy let either set any status); the request is claimed, the booking handed over and the payment started in one transaction, so it is paid once. The target pays with its own wallet or card, no agent markup; no e-mails |
| Reissue (`/v2/reissue/*`) | **Off by default** (`REISSUE_ENABLED=true`). All six endpoints are ported. `book` saves the new booking from the held server copy, pays through the booking payment engine (wallet, or card via the `REISSUE` bank flow) and calls the core-services exchange once, without retry; only a confirmed exchange writes the history, retires the old booking (7/29) and saves the record data. An unknown outcome is neither charged nor released and keeps `lock:REISSUE:<ref>` set without expiry until staff check the airline and delete it. A reissue never pays money back. Through core-services for Galileo, Sabre, TravelportNdc, EgyptAir* and RiyadhAir*; other suppliers get "not supported". The lock is the legacy Redis key `lock:REISSUE:<ref>` (`odeysys.portal.reissue.lock-ttl`, default 20m, must equal legacy `jwt.expiration.minutes`), so the two apps cannot reissue one booking at once. Prices come from the server's copy of the search (legacy trusted the browser's totals); tokens are not interchangeable with legacy. Another agency's booking answers 401 |

Extra environment for OTP: `NDC_MESSAGING_URL`, `NDC_MESSAGING_CLIENT_ID`, `NDC_MESSAGING_API_KEY`
(`NDC_MESSAGING_ACCEPT` optional): the legacy `NDC.messaging.url`, `client.id`, `api.key`, `accept`.

Extra environment for e-mails: `NDC_MESSAGING_RECIPIENTS_URL`, `PORTAL_FRONTEND_URL`, `PORTAL_ASSET_BASE_URL`, `MAIL_FROM_ADDRESS`, `MAIL_REGISTRATION_NOTIFY_TO` (optional `MAIL_ADMIN_CONTACT_NO`, `MAIL_ADMIN_CONTACT_EMAIL`).

Extra environment for top-up: `BOOKING_REF_PREFIX`, `PAYMENT_SURCHARGE_PERCENT`, `MPGS_BM_*` and `MPGS_CA_*` (session, order and capture URLs, merchant, username, password), `FAWRY_*` (merchant code, secure key, payment, status and callback URLs). See `odeysys-portal/src/main/resources/application.yml`.

Flight search settings (environment variables; defaults in code): `ODEYSYS_FLIGHT_SEARCH_ENABLED` (default `true` in application.yml), `ODEYSYS_FLIGHT_SEARCH_DEADLINE` (`75s`), `ODEYSYS_FLIGHT_SEARCH_MAX_CONCURRENT` (`50`), `ODEYSYS_FLIGHT_OFFER_TTL` (`20m`), and the supplier credential key `ODEYSYS_FLIGHT_CREDENTIALS_KEY` / `ODEYSYS_FLIGHT_CREDENTIALS_VECTOR` (the legacy `encode.key` / `encode.vector`; without them no supplier credential can be read and the search finds no accounts).

## Known gaps (next slices)

- **Session fields not filled yet** (legacy filled them for JSP pages): nationality list, `CURRENCYLIST`,
  `decimalCount` (needs the legacy `project.decimal.default/limit` values), `productDetails` JSON.
- **Sessions are per instance** (as on WildFly). Running several instances needs sticky sessions or Spring
  Session on Redis.
- **CSRF:** disabled, as in legacy, because the frontend sends no token. Revisit when the frontend can change
  (`SameSite` cookie or a CSRF header).
- Legacy and new servers do not share sessions: a user logs in on the one their frontend points to.
- **Top-up:** the cash top-up mail goes without the receipt attachment (MailService has no attachments yet); the MPGS "Approve Top UP" approval mail is not ported; the wallet netting the legacy `GET /v2/topUp` did is dropped (the read is read-only).
- **Pricing stage:** the `proFlight` rules (`TT_TS_RULES`, criteria, per-segment amounts) are evaluated directly in Java instead of generated Drools text, with the legacy semantics (first criterion per attribute, `&&` before `||`, rbd substring match, markups summed, discounts summed, largest service charge, discount and service-charge percentages on fare + markup, legacy ceil rounding). The staff markup (`TT_AGENCY_MARKUP`) keeps the legacy quirk of multiplying a percentage by the passenger count, on purpose, so prices match legacy. Not ported: user-group rules (criteria level 4, never matched in legacy either), cross-selling rules, the corporate deal-code offer fallback. Rules reload when `TT_TS_PRODUCTS.RULE_LAST_UPDATED` or the date changes.
- **Blacklisted flights** (`TT_TS_BLACKLIST_FLIGHTS` with its airport, country and POS tables) are removed from search results after pricing, with the legacy rules and quirks (searched date, inclusive window, case-sensitive airline code, a rule without flight numbers matching the route on any segment of an offer containing the airline). Not on branded fares, as in legacy. Flight tags are not ported (legacy never sent them to the REST frontend) and the country RBD check was dead code in legacy (its loader returned an empty list).
- **Result filters:** "baggage fares only" and, when `FILTER_BY_CABIN_ALLOWED` is on, the searched cabin, as in legacy (an offer without a cabin is dropped for Economy searches and kept for the others, a legacy quirk).
- **Supplier filtration** (legacy `FlightSearchFiltrationService.filterSupportedSupplier`) runs before the suppliers are called, in legacy order; an account it removes is not searched, and when none is left the search answers 409 "No Results" as before. Ported: the airport supplier-credential white/blacklist (`TT_AIRPORT_DETAILS.HAS_WHITELIST_SC/HAS_BLACKLIST_SC` + `TT_TS_AIRPORT_SUPPLIER_CREDENTIALS`; a whitelisted airport without credential rows blocks every credential; an airport with both flags set is treated as allowed with a warning, legacy crashed), credential route rules (`TT_TS_SUPPLIER_CREDENTIAL_ROUTES`, `ALL`/`-11` wildcards, `ALL`-`ALL` ignored, a read error disables the step), `PCC_CLASSIFICATION` 1 or 2, the credential currency (same as the agency's or a non-zero global exchange rate), no multi-city for ShoraNDC, IndiaAirLine, the AirSial and FlyAdeal families and SereneAir, and the preferred airlines of the search form. Legacy quirk kept on purpose: **once a preferred airline is chosen, every NDC supplier is removed** except the GDS ones (NDCGal, AmdNDC, AmadeusNDC, AmadeusUAENDC, AmadeusKSANDC, NDCsbr, TravelportNdc, unless an LCC code such as G9 or 6E is preferred) and a few names matched by case-sensitive substring (`FlyDubai` for FZ, so `FlyDubi`/`FlyDubiUAE` are removed; `SalamAir`, `AirArbiaUAE`, `AirArabiaEgypt`, `AirArabiaKSA`, `JazeeraAirways`, `FlyEgypt` match no NDC supplier name). Not ported: a blacklisted credential route on a credential that has airline rules keeps the credential (legacy applied it later to the offers' airlines); the search-PCC check is implied by loading only `PCC_CODE_TYPE = 0`; the cabin, exclude-LCC and search-hit checks have no effect on NDC suppliers.
- **Deal and promo codes in the NDC request.** Deal codes (`TT_TS_GDS_DEALCODE` with its country and airport tables) go to NDCGal and the Ethiopian suppliers, newest change first, duplicates kept; the query is limited to the agency's GDS accounts and, when it has none, not limited at all (legacy quirk that gives the Ethiopian suppliers their codes); travel date = first leg at 00:00, routes checked by country or by airport as legacy. Legacy kept deal codes on the shared supplier configuration from one search to the next: not reproduced. Admin promo codes (`TT_TS_LCC_PROMO_CODE` + routes, `-11` = any airport) go to every NDC account after the credential's `PROMO_CODE`, without duplicates; `SALES_VALID_TO` is compared with the current date and time, so a code stops on its last sales day at 00:00 (legacy quirk kept). Parameters are bound (legacy concatenated them).
- **Sponsored flights** (`TT_TS_SPONSORED_FLIGHT_POS` + `TT_TS_SPONSORED_FLIGHTS` for the session country and trip type): the first offer of the final result whose credential and segment route equal the rule's route key, whose segments all depart and arrive within the rule's dates on the rule's marketing airline and, when the rule has a flight number, include it, gets `properties.sponsored = true`; offers are not reordered. Branded fares are never sponsored.
- **Flight search gaps:** still disabled by default because these are not ported yet: GDS and LCC direct connectors (their accounts are skipped). Kept from legacy on purpose: `withBaggage` is always false for NDC offers; non-stop is not applied to NDC suppliers. Different from legacy: a credential without a timeout gets the default instead of none; change/cancel fee percentages other than 0 and 100 are shown (legacy lost them).
- **Fare confirmation:** the flight token is a random opaque 256-bit value (Base64url), not the legacy JWT: the confirmed flight (offer, prices, query, fare-confirm response id and confirmed offer id, V2 flags, agent markup, booking cycle id) stays in Redis under `flight:token:<token>` for `ODEYSYS_FLIGHT_OFFER_TTL`, and every read or delete checks that the agency and user own it (legacy trusted the token alone). `DELETE /v2/booking/offer` answers 204 also for an unknown or foreign token and deletes only an owned one; a blank token is 400. The credential timeouts `FARE_CONFIRM_AFTER_SEARCH_CONNECTION_TIMEOUT` / `_READ_TIMEOUT` apply, a null or 0 value means the default (legacy: no timeout). Not ported on purpose: the supplier-action and failed-rule audit rows legacy wrote through stored procedures (no database writes here), `passengerFareCheckAncillaries` (never set by legacy either). The 409 body has `"technical":null` (legacy put the request URI there). Supplier details are logged, never returned.
- **Passenger page (`pax-details`, `fare-rule-check-pax`, `add-pax`).** Stricter than legacy: the flight is read only by the agency and user who confirmed it (legacy trusted the token alone), and the supplier, credential, offer and response ids come from the server-side flight, never from the browser. Kept from legacy on purpose: `bookAndHoldAllowed` needs more than 24 whole hours before departure (48 for EgyptAir/Nile Air sold through Galileo or Sabre, which never applies to NDC suppliers); hold and book follow the airline rules exactly as `validateBookAndHold` (round-trip booking skips the airline-rule count, any error means not allowed); fare-rule `origin`/`destination` keep the spaces legacy cut around them; add-pax always sends the confirmed offer id as `selectedOfferId` with the latest response id, the FlyDubai head-office placeholder contact address legacy put on every passenger, the dialing code as "null" when missing, and the phone number as legacy's `long` (leading zeros dropped). Fixed: legacy `checkIfInternational` compared `Integer` country ids by identity and kept the answer in a field shared by all requests; the intended rule is used (a leg between two countries, or inside a country other than Egypt; round trip: first leg). Not ported: the per-agency card surcharge lookup and the UCCF charge (`surchargepayment` is the configured `odeysys.portal.payment.surcharge`, `uccfTxn` false and `uccfTxnCharge` 0; the frontend reads neither), the LCC keep-alive call, the server-side supplier validation of the booking step. Different from legacy: fare-rule-check-pax answers 410/400 like the other steps (legacy wrapped every error into a 500 `ExcDto`); add-pax for a supplier outside the V2 flow answers 409 "Adding passengers is not supported for the selected flight.", and a timeout or unreadable answer 409 "Adding passengers failed, please try again." (legacy answered 200 with null ids or 409 "technical error while parsing fareConfirm data"); a supplier refusal is 400 `ExcDto` with the service message and context values, as legacy; add-pax uses the credential's fare-confirm timeouts (legacy had none). A missing default phone gives none (legacy 500).
- **Fare recheck (`fare-recheck-book`, `fare-recheck-hold`).** The supplier is called only when ssr-quote asked for a fare check and baggage, a meal or a seat was chosen. **Selected extras** (bundles, baggage, meals, seats) count in the recheck, hold, book-and-pay and pay-after-hold: each carries a server signature over its price, flight token and currency, so the browser's price is never trusted; a changed, expired or foreign one is a 400 before anything is saved. Extras the supplier call cannot carry (NDC V1 takes bundles only) are a 409. `ODEYSYS_FLIGHT_SIGNATURE_SECRET` signs them: set the same value on every instance, otherwise each start uses a random one and open quotes are lost. The codes and EMDs the supplier answers for extras are not saved yet. `ORDER_TOTAL` includes the extras after booking (legacy dropped them). Different from legacy: a missing passenger list is a 400 (legacy failed with a 500); a credential no longer searchable is 410 like a gone flight.
- **Book and hold (`save-book-and-hold`).** Stricter than legacy: refused (409 `ExcDto` "Hold booking is not allowed for the selected flight.") when the passenger page would not offer the hold (`PassengerDetailsService.bookAndHoldAllowed`; legacy only hid the button) or the supplier has no hold connector; the supplier account must still be searchable by the agency (else 410); every row comes from the server-side flight (legacy rebuilt the booking from the browser's data and checked it for tampering, a check that has nothing to do here); the database writes before the supplier call are one transaction (legacy used five). A supplier timeout or unreadable answer is written as failed with an ERROR log "check the airline for a PNR" (the hold may exist at the airline). Kept from legacy: order id `<agencyCode><agency 3><branch 3>ORD<yyMMdd><6 random>`, booking ref `<BOOKING_REF_PREFIX>-BR-F<yyMMdd><6 random>`, payment due date from the travel date, the GDS PNR or (allowed vendor) the airline PNR decides "on hold". Not ported: booking e-mails (legacy `sendBookingMails`), BSP commission (Amadeus/Galileo only), ancillaries/seats/bundles, continuing a previous order (legacy search-booking `ORDER_ID` session attribute).
- **Booking details.** Where legacy failed with a 500 the port answers with a value instead: a booking without a product reference (lock 0), a pax segment with no fare (price null), a customer city or traveller id that is not a number (kept as typed, no lookup), a booking without journeys or invoice (empty sector, null voucher date and invoice number), a null first note text (read as empty), a refund row with no cancellation charge (null), a cancellation rule with no levy type or amount (no charge, 0). The cancellation charge split uses a dot decimal separator whatever the server locale (legacy used the JVM default). The order's customer is the lowest `CUSTOMER_SEQ` and documents are sorted by `DOC_SEQ` (legacy took them from an unordered set). `payAfterHoldBooking` reads the last modified note, as legacy did after sorting the notes. A null fare or markup counts as 0 in the costing, and a note without author shows "System". A failed lookup hides its button (legacy failed the whole page when the agency's `REFUND_ALLOWED` could not be read). The void rule needs the passengers of procedure `GET_PASSENGER_DETAILS`; they are taken from the rows already loaded instead of calling it. The supplier lists are in `SupplierAfterSales`. Needs the legacy migrations up to `TT_TS_FB_PASSENGER_SSR_CODE`, `HOLD_TIME_LIMIT`, `IS_PNR_RELEASED` and `IS_RESTRICTED_AIRLINE`: without the first three the page fails, without the last the void button stays hidden.
- **Error body `data`.** `ApiError` now carries legacy's `data` (left out when null, never on a 5xx); only the failed booking fills it so far.
- **Flights not ported yet:** booking, itinerary, reissue, refund, import/transfer PNR, native command, `myQuotes` list and `v2/quotation` (they need the flight model and the rewritten connectors, see `docs/flight-connectors.md`).

## Admin app (odeysys-admin)

Replaces `odeysysadmin-tt` (about 518 endpoints). Ported so far:

| Area | Endpoints |
|---|---|
| Login (`/Admin2`) | `POST loginAction`, `GET logout`, `GET userDetails`, `GET userRolePermission` |
| OTP step (`/Admin2/otp`) | `POST send`, `POST verify`, `POST resend` (switch: `TT_TS_SETTINGS` `OTP_ADMIN_STATUS`, not the portal's `OTP_STATUS`) |
| Passwords | `POST /Admin2/changePassword/`, `POST /Admin2/expirePassword`, `GET /Admin2/checkCredentials`, `POST /Admin2/resetPassword`, `POST /Admin2/resetPasswordDetails`, `GET /settings/password` |
| Departments (`/Admin2/department`) | `GET searchDepartmentResult`, `GET {id}`, `GET getQueueList`, `GET check-duplicate`, `POST`, `PUT {id}`, `PATCH approveOrReject/{id}`, `PATCH activateOrDeactivate/{id}`, `DELETE deleteDepartment/{id}` (soft delete) |
| Roles (`/Admin2/role`) | `GET search`, `GET {id}`, `GET checkNameIsExist`, `POST add`, `POST copy`, `PUT update/{id}`, `PATCH approvalStatus/{id}`, `PATCH updateStatus/{id}` |
| Staff (`/Admin2/Staff`) | `POST search`, `GET {id}`, `GET isUserNameExist`, `GET isEmailExist`, `POST`, `PUT {id}`, `PUT approve-reject/{id}`, `PUT enable-disable/{id}` |
| Drop-downs of the staff pages | `GET /Admin2/lookup/userTypeList`, `GET /Admin2/lookup/userRoles`, `GET /Admin2/operatingCountry`, `GET /Master2/Branch/lookup/branches`, `POST /Master2/Branch/operatingCountry` |
| User lock (`/Admin2/UserLockManager`) | `GET checkStatus?id`, `PATCH unlockUser?id` (staff and agents) |
| Agents (`/userManagement2/agent`) | `GET ?agentId=<agency group id>` (search), `GET {id}`, `PATCH {id}`, `PATCH {id}/status` |
| Agencies (`/Admin2/agency`) | `POST search`, `GET {id}`, `POST by-branch`, `GET agencies`, `POST staff`, `GET is-unique-name` (true when the name is taken), `GET product-options`, `PATCH approveOrReject`, `POST` (header `Idempotency-Key`), `PUT {id}` |
| Lists of the agency form | `GET /Master2/Branch/{id}`, `GET /Master2/Branch/{code}/contacts`, `GET /Master2/Branch/mappingDetails?branchCode` (suppliers and accounts), `POST /Master2/state/search`, `GET /Master2/city/searchCity`, `GET /Admin2/lookup/paymentModes` |
| Operating countries (`/Admin2/operatingCountry`) | `GET {id}`, `GET check-duplicate`, `POST`, `PUT {id}`, `PATCH approveOrReject` |
| Lists of the operating country page | `GET /Master2/Branch/operatingCountry/{id}`, `GET /Master2/country/searchCountry`, `GET /Master2/currency` |
| Country POS drop-down (agency assignment) | `GET /Master2/Branch/countryPOS-branches` |
| Agent login details (`/Admin2/loginDetails`) | `POST search`, `POST download` (.xls) |
| Search booking | `POST /Booking2/search`, `GET /Booking2/payment-statuses`, `GET /Booking2/booking-statuses`, `PATCH /v2/bookingDetails2/lockUnLock`. **Not ported yet:** refund and void requests (`/Booking2/refunded-requests`), booking details, and booking a flight |
| My Quotes (`/Admin2/booking`) | `POST myQuotes`, `POST downloadMyQuotes`, `PATCH rejectMyQuotesStatus/{quotesNo}`. **Not ported:** `POST getPortalSession` (with the booking pages) |
| Agency categories (`/Admin2/orgcategories`) | `GET` (search), `GET unassigned-attributes`, `GET {id}`, `POST`, `PUT {id}`, `PATCH {id}/status?status` |
| Agency assignment (`/Admin2/agency-assignment`) | `GET` (search), `GET {id}?fullData`, `GET export?categoryIds` (.xls), `POST`, `PUT {id}/overwrite`, `PATCH {id}/assign`, `PATCH {id}/unassign`, `PATCH {id}/status?status` |
| Registration requests (`/Admin2/registrationRequest`) | `GET` (search), `GET {id}` (the start of the agency form), `PATCH approvalStatus/{id}` (1 in progress, 2 approved, 3 rejected) |
| Top-ups (`/Admin2/topup`) | `POST /` (a cash top-up for an agency or branch), `POST search`, `POST downloadSearchResult` (.xls), `GET payment-methods`, `GET status-list`, `PUT action` (1 approve, 2 reject), `POST check-status` (Fawry) |
| Reports (`/Admin2/reports`) | `POST total-due-report`, `POST download-totalDueReportExcel`, `POST statement-report`, `POST download-statementReportExcel`, `POST sales-report`, `POST download-excel-sales-report`, `POST bookReport`, `POST downloadBookingReport`, `POST sync-pnr-report`, `POST download-sync-pnr-report-excel`, `GET release-pnr-report`, `GET release-pnr-report/export`, `POST quotationReport`, `POST downloadQuotationReport`, `POST transfer-pnr`, `POST transfer-pnr/export`, `GET daily-sales-report`, `GET daily-sales-report/export` (.xlsx), `GET agency-assigment`, `POST financeReport`, `POST downloadFinanceReport` (.csv in a zip), `POST agency-wallet`, `POST download-agency-wallet-report-excel`, `GET wallet-history-report`, `GET wallet-history-report/download`, `GET /`, `POST AR-ledger`, `POST download-AR-ledger-report-excel` (.xlsx) ( each spreadsheet holds every row) |
| Files | `POST /file/upload` (the uuid a form sends back), `GET /download?url=` (logged-in users only) |

Environment: the same `DB_*`, `REDIS_*`, `LOGIN_*` (the failed-login counter in Redis is shared with the portal and
legacy), `NDC_MESSAGING_*`, `MAIL_FROM_ADDRESS`, `MAIL_ADMIN_CONTACT_*` and `ALLOWED_ORIGINS` (the admin frontend's
origins) as the portal, plus `ADMIN_FRONTEND_URL` (reset links and e-mail images) and the
portal's `BOOKING_REF_PREFIX`, `FILES_ROOT` and `FILES_UPLOAD_DIR` (all required; agency files go to `<FILES_ROOT>/fstore/org/`); see
`odeysys-admin/src/main/resources/application.yml`.

Differences from legacy: a refused login is 401 and an expired password 403 with the `ApiError` body (as legacy
master); an unexpected error during login is a 500 (legacy answered 200 without logging in); the OTP calls must come
from the session that passed the password; on success `viewForm` is always `redirect:/Dashboard/dashboard` (legacy
used the user's first menu tab; the frontend does not read it); a menu id returned twice no longer fails
`userRolePermission`; the user lookup binds the name as a parameter (legacy concatenated it into the query).
Passwords: change-password acts only on the logged-in user (legacy trusted the body's `userId`); the expired-password
change needs the session whose login answered "expired" (legacy kept the plaintext password in the session, and
failed with a 500 without it; now 401) and also records the password history; reset links use `ADMIN_FRONTEND_URL`
(legacy: the Referer header); a reset checks the link before the password rules and closes every open link.
Departments: `activateOrDeactivate` takes only 0 and 1 (legacy stored any number, so -1 deleted a department without the
staff check) and `approveOrReject` only 1 and 2 (legacy rejected on any other number), otherwise 400; a deleted
department can no longer be updated (legacy brought it back); a failed write is a 500 (legacy answered 201 or 204);
`%` and `_` in the searched name are plain characters. New rows take their id from `TT_SEQUENCES` `CONTENT_ID`, the
counter legacy uses.
Roles: the permissions are written to both `TT_TS_ROLE_MENU_PERMISSIONS` and the old `TT_TS_ROLE_TAB_MENU` (legacy JSP
screens), in one transaction (legacy used several, and answered 201 or 204 when the second one failed); a taken name is
409 and a name with other characters than letters and spaces 400 (legacy only offered `checkNameIsExist`); an unknown
role is 404 (legacy 500); `approvalStatus/{id}` takes only 1 and 2 (legacy rejected on 0) and `updateStatus/{id}` only 0
and 1; a copy keeps the rights on screens without a menu key (legacy failed on them).
Staff: a user can open and change only the staff their own search lists (legacy: any id); the user type must be 4, 6, 7
or 8 (legacy took 1, super admin), a new user always gets a type that `userTypeList` offers the creator, and staff users
cannot change a type; a taken login name is 409 (legacy a general 400); `approve-reject` and `enable-disable` answer 404 for an unknown
staff member and report failures (legacy always 204), and `enable-disable` takes only 0 and 1 and leaves the departments
alone; an approval also stores who gave it. The change, its `NDC_AUDIT_LOG` row and the password history are one
transaction; `CHANGES` holds the fields of `GET {id}`, not the legacy entity dump. The credentials e-mail links to
`ADMIN_FRONTEND_URL`, and its copy in `TT_TS_EMAIL_NOTIFICATION` has the password masked.
Drop-downs: `POST /Master2/Branch/operatingCountry` answers an empty list for no countries (legacy 500) and sorts by name.
User lock: `checkStatus` answers "locked" for a password lock or an OTP lock (legacy only when both were on, though
`unlockUser` acted on either); staff outside the user's own list and unknown ids are 404 (legacy: any id, and a 500);
a user without a `TT_USER_OTP` row can be checked and unlocked (legacy 500). Agents are limited like the agent pages
below. Unlock and its audit row are one transaction.
Agents and agencies: users other than super admins and company staff only reach the agencies of their own branches and
those agencies' agents, otherwise 404 or an empty list (legacy limited only the agency search, and not when a branch was
sent or the user had none); ids that are not agents are 404. An agency owner has no `TT_TS_AGENT_STAFF` row: the list now
shows their real status (legacy always active) and the status change works for them (legacy answered 204, wrote the
audit row and changed nothing); `DISABLE_SIGNIN` still follows the approval of the agency. Changing an e-mail or phone
updates the agency's owner contact only when the agent is the owner (legacy: for any agent), and for other agents the
copy the portal shows (`TT_TS_AGENT_STAFF`, legacy left it old). Only a super admin can change an agent: 403 (legacy
500); invalid data is 400 (legacy 500). The search binds its values (legacy concatenated them).
The agency drop-downs follow the same branch rule (legacy: any branch id that was sent). `approveOrReject` answers 404 for
an unknown agency and an error when it fails (legacy 200 with `success: false`, which the frontend shows as a success);
the agency, its owner's login, the default classification "C" and both audit logs are one transaction, the e-mail follows
it; an agency that already has a classification keeps it (legacy added "C" beside it). `GET {id}` is 404 for an unknown
agency (legacy 200 with every field null) and only reads: auto-reissue accounts that are no longer valid are left out
(legacy also deleted them); payment options, contacts and accounts come in their stored order.
Adding and changing an agency: missing required fields are 400 "Please Complete The Required Input Fields" (legacy 500),
so are negative limits; the branch must be one of the user's; a name the branch already has is 409 (on a change only when
the name or branch changed: old data has duplicates). A new agency is always pending and closed. On a change
`approvalStatus` must be 0, 1 or 2; 0 closes the agency until it is approved again, 2 sends the rejection e-mail, 1 sends
none (as legacy). The owner's login name follows a changed e-mail (legacy kept the old one, so the owner was no longer
found); only a super admin can change it (403), a taken one is 409. All tables are one transaction that locks the wallet;
balances are worked out as in legacy. The second request with the same `Idempotency-Key` within a minute is 400.
Columns that are not on the form keep their values, but PCCs per airline or route are removed by a change, as in legacy.
Latitude and longitude are not looked up. Files: only uploads, or paths the agency already has; documents pdf, doc, docx,
webp, jpg, jpeg, png, logos gif, png, jpg, jpeg, webp; `TT_ORG_DOCUMENTS.NAME` is the file name (legacy: the month). A
supplier without a description is kept (legacy dropped it). The search-limit flag counts for a new agency too (legacy
always stored 1); legacy's Redis copy of the limits is not refreshed here, only by its own scheduler. The audit rows leave
out the bank accounts, and the copies of the two e-mails to a new owner have the password masked.
Lists of the agency form: a branch, its contacts and its suppliers are 404 for a branch that is not the user's or does not
exist (legacy: any branch, and 200 with an empty body); `mappingDetails` ignores `parentOrgId`, which the frontend never
sends, and preselects every active supplier that works with PCCs (legacy: some of them only with an active account).
States and cities bind their values (legacy concatenated them), `%` and `_` are plain characters, and come in the order
they were added; company staff see only those they approve, as in legacy.
Registration requests: an unknown request is 404 (legacy 500, and 204 for a status change); an approved one cannot be
rejected or reopened (409; legacy allowed it), approving it again changes nothing; a request date that is not MM/dd/yyyy is
400 (legacy then ignored the status too); the agency's phone has its own country code (legacy put the contact's code before
it). As in legacy every admin sees all requests, nobody is mailed, and the frontend approves a request with a second call
after the agency is added.
Agent login details: limited to the agencies of the user's branches (legacy limited only the drop-down, and without an agency
showed everyone's logins). The spreadsheet holds every match up to 65,000 rows, above that 400 (legacy wrote only the page on
screen), with the header in the colours of the other reports. A range needs both days as MM/dd/yyyy, else 400 (legacy
answered an empty list). Logins come newest first and the summary by agency and agent, where legacy had no order; an agent
who was renamed has the name of their last login.
My Quotes: limited to the user's branches like the reports, 403 for another branch (legacy gave no rows); without an agency
it is every quote of the branch. The spreadsheet holds every match (legacy stopped at 10 quotes). Rejecting a quote that does
not exist or belongs to another branch is 404 (legacy answered `true`, and let anyone reject any quote); the reason has to be
1 to 6 and the status 2. Either day may be left out, and a day that does not parse is 400. A saved flight can be viewed but
not booked yet: the page's next step needs `getPortalSession` and the admin fare confirmation. The saved flights come
without `metadata`, as in the portal.
Operating countries: a change is one transaction, and one that fails is an error (legacy answered 201 or 204 even when
nothing was saved). A taken name is 409 on create, rename and approval; legacy checked it only before an approval, which it
then skipped while answering 204. The stored name is checked, not the one in the request. An unknown id, or the id of a
branch or agency, is 404. An approval status other than 1 and 2 (0 to 2 on an edit) is 400. An edit keeps who created the
country and when. One added by company staff waits for approval like any other (legacy stored no approval status). Nothing
is written to the audit log, as in legacy. The airlines of a new country are added without the `AIRLINE_MAP_PRC` procedure.
`countryPOS-branches` answers an empty list to a user without branches (legacy 500); only super admins see every branch.
Agency categories: `PUT` answers the category as saved (legacy answered it as it was before), and a missing `isDefault`,
`haveDefaultValue` or `canEdit` keeps the stored value (the edit page never sends the first two, so in legacy every edit
cleared them). Attributes that are not sent stay, as in legacy. A category with `canEdit` false (Classification) cannot be
changed, 409 (legacy left that to the page). An attribute of another category is 409 (legacy moved it), a blank attribute name
400. Not ported: `POST {id}/saveoption`, which saved nothing in legacy and which the frontend never calls.
Agency assignment: a change is one transaction with the category locked (legacy's overwrite deleted the agencies first, and
lost them when the rest failed; two changes at once could give an agency two attributes of a single-choice category). The
chosen agencies must belong to the chosen branches, else 400 (legacy stored any number); no agency is 400 (legacy 500). A
change uses the category and attribute of the assignment, not those of the body. Overwriting with all agencies of a branch
works when they already have this attribute (legacy 409). `status` is set as sent (legacy ignored it and switched, so a page
that was out of date did the opposite) and switched only when it is missing. An unknown assignment is 400 everywhere (legacy
500 for `GET {id}` and the status), an unknown category 404 and an export of several categories 400 (legacy 500). The list is
in the order of creation. As in legacy every admin changes the agencies of all branches, removing the last agency deletes the
assignment, and classification C always keeps one.
Top-ups: only a top-up that waits for approval can be approved or rejected, anything else is 409 (legacy answered 200; one
still to be paid online was credited, even by a rejection), an unknown one or one of another branch is 404; the top-up and
the wallet are locked, so two approvals at once credit once (legacy could credit twice). `SETTLEMENT_DETAILS` keeps the
credit that was really paid (legacy wrote another amount when the top-up balance helped to pay). A failed approval is
logged, not mailed. The list shows every top-up once, finds both spellings of a payment type (`bankTransfer`,
`BANK_TRANSFER`), and ignores a blank payment mode. Adding one writes the rows of the portal's cash top-up (the SQL is shared
in `common.topup`), in one transaction with the wallet locked: a second top-up with the same receipt number for the same
agency or branch is 409 unless the first was rejected (a double click made two in legacy); a branch that is not the user's,
or an agency not of that branch, is 403 (legacy 409); an amount of 0 or less, or a missing or unknown payment type, is 400
(legacy saved or failed with 500). Not ported: the two legacy mails of a new top-up ("Approve Top UP" with the receipt to
finance, and the creation mail); the receipt is stored under `<store path>TopUp/<yyyy>/<MM>/<order id>/` with its upload
name. Needs `BOOKING_REF_PREFIX`, the same as the portal. `check-status` asks Fawry about a pending payment and records it
with the code of the portal's Fawry callback (`common.topup`): a paid one waits for approval, an expired one gets status 7.
It is recorded once, also when the callback comes at the same time (legacy could do it twice), and only when Fawry reports
the top-up's amount, else 409 (legacy did not compare). The agency and its user are read from the stored payment, not from
the request; a top-up of another branch is 404, and Fawry's own error or no answer is 400. The legacy mail to the agency is
not sent, as after the portal's callback. Needs `FAWRY_MERCHANT_CODE`, `FAWRY_SECURE_KEY` and `FAWRY_STATUS_URL`, the same
as the portal; without them only this check fails. Not ported yet: the receipt endpoints (`receipt/read`,
`downloadReceiptExcel`, `downloadReceiptsExcel`), which no released frontend calls.
Reports (total due, statement, sales, bookings): the rows of every agency of the branches (agency id -11), of the agencies chosen,
or with no agency the branches' own; same rows, amounts and spreadsheets as legacy. Who may ask for what follows legacy
`OrganizationScopeService` (which legacy applied to the sales report only): user types 1, 2, 5 and 9 any branch; 4, 6, 7
and 8 only their assigned branches (-11 as a branch = all of them) and those branches' agencies; anyone else, or a request
with nothing of theirs, is 403. A request without branches and agencies gives no rows (legacy failed with 500 without
`branchIds`). Every filter is a bound parameter (legacy put them in the SQL). Statement: a page without `page` is the first
(legacy returned none); the spreadsheet shows an amount and wallet balance once per transaction and status, in the order
branch, agency, issue time, transaction, status (procedure `ZOHO_SHOW_STMT_REPORT` did the same, but depended on the order
MySQL read the rows, so it sometimes showed an amount twice), and an unknown initiator is empty (legacy wrote "null").
Sales: an empty spreadsheet has the totals row (legacy failed with 500).
Bookings: newest first (legacy had no order); a page without `page` is the first and without `size` holds every row
(legacy did not); a trip date matches any time that day (legacy matched midnight only); a first segment without travel date
gives a null trip date (legacy failed with 500); the client name is a case-blind prefix with `%` and `_` taken literally. The
download is an .xls sent as `application/zip` named `Booking_Report.zip`, as legacy; its agency column leaves out a
missing code or name (legacy wrote "null null" for the branches' own bookings).
Sync PNR and released PNR reports: as in legacy they are not limited to the user's branches. Both are newest first
(sync had no order), every value is bound (released PNR put them in the SQL), and `total` counts the rows that can be
listed (legacy also counted syncs without user and releases without branch, so its total could pass the rows). Sync: a
call without `page` or `size` lists every sync or 10 a page (legacy failed with 500), and an empty spreadsheet has the
title only (legacy failed with 500). Released PNR: a range over 60 days is 409 "Date range should be less than 60 days"
as legacy; a day that is neither yyyy-MM-dd nor dd-MM-yyyy is 400 (legacy 500), and a dd-MM-yyyy day is read as such
(legacy put it in the SQL as typed and found nothing). Both spreadsheets hold every match: legacy exported only the page
shown when an order or booking was given.
Quotations: one branch, scoped like the other reports (legacy limited it to the user's branches the same way, but
answered with no rows instead of 403). The chosen agencies all count (legacy dropped the last one), -11 is every agency
of the branch (legacy matched nothing), and none is the branch's own quotes, as legacy. Duration 0 is today, 1 the last 7
days, 2 January of this year (legacy never set the month), any other the from/to days (MM/dd/yyyy; either may be left
out, legacy then failed or ignored it; a day that does not parse is 400, legacy gave no rows). Name, quote and company
match the start of the value and email any part, with `%` and `_` taken literally. An invalid email or a missing
`quoteStatusValue` is no longer a 500, and the spreadsheet is never another request's list (legacy kept the last result
in a shared field). The trip type is read from the flight widget with `LegacySerialReader`, never `ObjectInputStream`;
an unreadable widget gives "" as legacy. No search result is written to disk (legacy wrote `myQuote_resp.json`).
Transfer PNR: one query in place of procedure `TRANSFER_PNR_REPORT`, which put the values in its SQL; same rows (checked
on MySQL). The request is checked (legacy never ran its checks, so a bad day was 500): days are dd-MM-yyyy, and no agency
means every agency of the branches, as -11 (legacy failed with 500 unless the user was limited to branches). Chosen
agencies match either side whatever the branches, as legacy. Rows are counted and paged in SQL; the header row has no
borders.
Daily sales: calls legacy's procedure `DAILY_SALES_REPORT` as legacy did (it only writes temporary tables), for one agency
or, with no agency or agency 0, the branch's own bookings. -11 is 403 for everyone (legacy: 403 for users limited to
branches, 500 for others), a group without organization gives no rows (legacy 500), a bad day 400 (legacy 500), more than
60 days 409 as legacy. Paged in memory as legacy. The .xlsx is written by `SimpleXlsx` (common), without poi-ooxml: same
title, header, widths and cell types; the export ignores `page` and `size` (the frontend sends "undefined").
Search booking: one query in place of procedure `BOOKING_SEARCH_PRC` (same orders on MySQL), newest first, every value bound
(legacy put them in its SQL). As legacy: an airline PNR, booking reference, ticket or order id is looked for in every active
branch of the user, whatever branch was chosen; a passenger name, ticket or PNR ignores the booking dates; orders without a
client are left out; no agency means every order of the branch, like -11. Differences: booking status, refund id, invoice
number, client name (start of the name) and client email filter the list (legacy found nothing as soon as one was filled);
payment status filters by the order's transactions (legacy ignored it); a branch that is not the user's is 403 (legacy did
not check); no branch, a bad date or a range of a year or more is 400 (legacy an empty list); an unknown agency finds nothing
(legacy every agency); `total` is not cut at 1000. Only flight passengers are searched (legacy also insurance, hotel, car and
activity bookings). The lock uses the portal's code (`OrderLockService`) with legacy's rules; an unknown order, or one of
another branch, is 404 (legacy 500, and no branch check). Each call switches the lock, as legacy: releasing a lock that is
already free takes it. `PATCH /Booking2/{refId}/unlock`, which no frontend calls, is not ported.
Agency assignment: plain SQL in place of procedure `GET_ORGANIZATION_ASSIGNED_ATTRIBUTES_DETAILS`, same JSON including
`valueForExcel`; categories and attributes ordered by id (legacy had no order). As in legacy, any agency code.
Finance: calls legacy's procedure `FINANCE_REPORT` as legacy did, so each call still logs a row in `LOG_REPORT_HIT` and
writes temporary tables; the rows and amounts are the procedure's. Scoped like the other reports; -11 agencies is "ALL",
no agency the branches' own bookings, as legacy. As in legacy the procedure ignores every filter but the branches,
agencies, date type and from/to days. Differences: the page offset uses `size` (legacy always 10 a page), page 0 or less
is the first page (legacy failed with 500), a branch or agency without an organization code gives no rows without
calling the procedure (legacy did so only for users limited to branches; others got every organization), a missing
booking or travel date is null (legacy 500), the CSV is UTF-8 (legacy the server's default charset), and an empty
download is a zip holding the header only (legacy sent 0 bytes). Values keep legacy's text: "null" for a missing value,
`Double.toString` amounts (1.0E7 from ten million up).
Agency wallet: calls legacy's procedure `WALLET_REPORT` as legacy did (it only writes temporary tables) and converts the
amounts into the chosen currency as legacy (times 1 / rate; without a rate, -1, they stay in the organization's currency).
Differences: the branches and agencies are limited to the user's scope like the other reports (legacy did not check
them); `total` is the number of rows (legacy counted with another query, which could disagree); a missing amount is 0
(legacy reused the previous row's amount or failed with 500); an unknown currency gives a null currency name (legacy
500); the spreadsheet is written when there is nothing (legacy 500). Paged in memory as legacy; ids restart at 1 on
each page, as legacy.
PNR import history (`POST /Admin2/pnrHistoryReport`, `POST /Admin2/downloadPnrHistoryReportTest`): legacy's view
`RV_PNRIMPORT_HISTORY` with legacy's three filters (the chosen agencies whatever the branches, -11 the active approved
agencies of the branches, none the branches' own imports; same counts on MySQL), every value bound. Differences: scoped
like the other reports (legacy read no user); newest first (legacy had no order); no branch gives no rows (legacy: 500
on search, the whole view in the spreadsheet); no rows without a size is an empty list (legacy 500); a missing PCC is
null (legacy 500); a day that does not exist is 400. As legacy, without both a page and a size above 0 every import is
listed, and the sheet holds text cells only.
Wallet history: calls legacy's procedure `Agency_Wallet_History_Report` as legacy did (it only writes a temporary
table) for the group's organization; same lines (start balance, transactions, end balance), `creationTime` in epoch
milliseconds and an empty page as `{"payload":null,"total":0}`, as legacy. Differences: the group is checked like the
other reports (an agency under its branch; legacy did not check it); a day that is not yyyy-MM-dd is 400 and a database
error is 500 (legacy hid both behind an empty page); page 0 or less is the first page. `GET /Admin2/reports/` answers
200 with no body, as legacy, without filling the session values legacy set (no API reads them).
AR ledger: legacy's checks and messages (400 `{"message": ...}`), then legacy's procedures as legacy called them (they only
write temporary tables): `AR_LEDGER_REPORT` for a branch or an agency, `GET_ALL_TRANSACTIONS_PER_BRANCH` for every agency
of a branch (5 days at most), `GET_ALL_TRANSACTIONS_ALL_ORGANIZATIONS` for branch -11 (1 day). The last two are not in
legacy's repository, only in the database. Differences: scoped like the other reports (legacy did not check), so branch
-11 is 403 for users limited to branches; passengers and tickets are empty lists when the procedure has no such columns,
as the last two on the local database (legacy's mapper reads them by name, so it would fail with 500); an organization
without users is found (legacy 400); other failures have the usual 500 body (legacy's was empty).
Stored files (portal too): a file never replaces another one with the same name, it gets a suffix (legacy replaced it).
As in legacy, any logged-in admin user may call these endpoints: the screen rights are enforced by the frontend only.

The admin app scans only the `odeysys-common` packages it uses (see `AdminApplication`): the booking and payment
packages need beans only the portal provides. Add a package there when an admin feature needs it. The order lock is the
only part of `common.bookingdetails` it uses (`OrderLockConfig`).

Not ported yet: the legacy JSP leftovers (`/Admin2/{error}`, `/Admin2/userRoles`), `GET /settings/{actionKey}` and
every other admin feature.
