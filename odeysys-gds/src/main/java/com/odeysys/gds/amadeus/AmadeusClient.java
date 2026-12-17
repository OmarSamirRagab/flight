package com.odeysys.gds.amadeus;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Amadeus Web Services with SOAP header 4: port of the headers of legacy {@code AmadeusRequestUtil}
 * ({@code getStatelessRequestHeader4_0}, {@code getStatefulRequestHeader4_0}, {@code getSessionSignoutRequest}),
 * {@code WSSecurityUtil} (password digest) and {@code AmadeusWSUtil.getSessionMap} / {@code securitySignout}.
 * <p>
 * A stateless call carries the login itself. A stateful session starts with its first call, which carries the login
 * and asks for a session; Amadeus answers with the session id, sequence number and security token, and every further
 * call of the session carries those with the next sequence number. A started session is always signed out. Requests,
 * answers, passwords, digests and tokens are never logged.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class AmadeusClient {

    static final String SUPPLIER = "Amadeus";

    /** Credential fields; the {@code _action} ones hold the action URI of each service. */
    static final String OFFICE = "office_id";
    private static final String URL = "endpoint_URL";
    private static final String WSAP = "WSAP";
    private static final String USER = "userId";
    private static final String SECRET = "password";
    private static final String SIGN_OUT = "Security_Signout_action";
    private static final List<String> LOGIN_FIELDS = List.of(URL, WSAP, OFFICE, USER, SECRET);

    private static final String SESSION_NS = "http://xml.amadeus.com/2010/06/Session_v3";
    private static final String ADDRESSING_NS = "http://www.w3.org/2005/08/addressing";
    private static final String WSSE_NS =
            "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";
    private static final String WSU_NS =
            "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String TOKEN_PROFILE = "http://docs.oasis-open.org/wss/2004/01/";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AmadeusSoap soap;

    /** Nothing was sent: the credential is not complete. The message is safe to show and to log. */
    static final class SessionException extends RuntimeException {
        SessionException(String message) {
            super(message, null, false, false);
        }
    }

    /**
     * One call without a session, as legacy reads and cancels PNRs.
     *
     * @param action credential field with the service's action URI
     * @throws SessionException when the credential lacks a field; nothing was sent
     */
    SoapReply stateless(SupplierAccount account, String action, String body) {
        check(account, Stream.of(action));
        return send(account, action, login(account, action, null), body).reply();
    }

    /**
     * A stateful session; close it with try-with-resources. Nothing is sent until its first call.
     *
     * @param actions the credential fields of the services the caller will call
     * @throws SessionException when the credential lacks a field; nothing was sent
     */
    Session open(SupplierAccount account, String... actions) {
        check(account, Stream.concat(Stream.of(SIGN_OUT), Stream.of(actions)));
        return new Session(account);
    }

    private static void check(SupplierAccount account, Stream<String> actions) {
        List<String> missing = Stream.concat(LOGIN_FIELDS.stream(), actions)
                .filter(field -> account.credential(field).filter(v -> !v.isBlank()).isEmpty()).toList();
        if (!missing.isEmpty()) {
            log.error("[AmadeusClient] credential {} has no {}", account.credentialId(), missing);
            throw new SessionException("The Amadeus credential is not complete.");
        }
    }

    /** What Amadeus gave back about the session: its id, the sequence number of the call and the token. */
    record SessionState(String id, int sequence, String token) {

        static Optional<SessionState> of(byte[] body) {
            return SoapXml.parse(body).flatMap(SessionState::of);
        }

        static Optional<SessionState> of(Document document) {
            Optional<Element> session = SoapXml.first(document, "Header").flatMap(h -> SoapXml.first(h, "Session"));
            Optional<String> id = session.flatMap(s -> text(s, "SessionId"));
            Optional<String> token = session.flatMap(s -> text(s, "SecurityToken"));
            Optional<Integer> sequence = session.flatMap(s -> text(s, "SequenceNumber")).flatMap(n -> {
                try {
                    return Optional.of(Integer.parseInt(n));
                } catch (NumberFormatException e) {
                    return Optional.empty();
                }
            });
            if (id.isEmpty() || token.isEmpty() || sequence.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new SessionState(id.get(), sequence.get(), token.get()));
        }

        private static Optional<String> text(Element parent, String name) {
            return SoapXml.first(parent, name).map(Element::getTextContent).map(String::trim).filter(t -> !t.isEmpty());
        }

        @Override
        public String toString() {
            return "SessionState[sequence=" + sequence + "]";
        }
    }

    /** One Amadeus session: its calls see each other's changes until it is signed out. */
    final class Session implements AutoCloseable {

        private final SupplierAccount account;
        private SessionState state;
        private boolean started;
        private boolean closed;

        private Session(SupplierAccount account) {
            this.account = account;
        }

        /**
         * Sent once. The first call starts the session; when it gives no session back, the session is lost and every
         * further call answers {@code NoAnswer} without sending anything.
         *
         * @param action credential field with the service's action URI
         */
        SoapReply call(String action, String body) {
            if (closed || (started && state == null)) {
                return new SoapReply.NoAnswer("no Amadeus session", false);
            }
            String header = started ? inSeries(account, action, state, "InSeries") : login(account, action, "Start");
            started = true;
            Sent sent = send(account, action, header, body);
            // Amadeus answers with the sequence number of the call; a call without answer still used its number.
            state = sent.state().orElse(state == null ? null
                    : new SessionState(state.id(), state.sequence() + 1, state.token()));
            if (state == null) {
                log.warn("[AmadeusClient][session] credential {} no session: {}", account.credentialId(),
                        describe(sent.reply()));
            }
            return sent.reply();
        }

        /** Signs the session out. Never fails: the work of the session is done, and Amadeus ends idle sessions. */
        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (state == null) {
                return;
            }
            try {
                Sent sent = send(account, SIGN_OUT, inSeries(account, SIGN_OUT, state, "End"),
                        "<vls:Security_SignOut xmlns:vls=\"http://xml.amadeus.com/VLSSOQ_04_1_1A\"/>");
                if (!(sent.reply() instanceof SoapReply.Answer)) {
                    log.warn("[AmadeusClient][close] credential {} session not signed out, it expires by itself: {}",
                            account.credentialId(), describe(sent.reply()));
                }
            } catch (RuntimeException e) {
                log.warn("[AmadeusClient][close] credential {} session not signed out: {}", account.credentialId(),
                        e.getClass().getSimpleName());
            }
        }

        @Override
        public String toString() {
            return "Session[credential=" + account.credentialId() + "]";
        }
    }

    private static String describe(SoapReply reply) {
        return switch (reply) {
            case SoapReply.Answer ignored -> "answer without session";
            case SoapReply.Fault fault -> "fault " + fault.code();
            case SoapReply.NoAnswer none -> none.reason();
        };
    }

    private record Sent(SoapReply reply, Optional<SessionState> state) {}

    /** Keeps the body also when it comes with an HTTP error: an Amadeus fault still reports the session. */
    private Sent send(SupplierAccount account, String action, String header, String body) {
        byte[][] received = new byte[1][];
        String envelope = "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\">" + header
                + "<soapenv:Body>" + body + "</soapenv:Body></soapenv:Envelope>";
        SoapReply reply = SoapReply.of(() -> {
            try {
                received[0] = soap.post(endpoint(account), account.connectTimeoutMs(), account.readTimeoutMs(),
                        field(account, action), envelope);
            } catch (RestClientResponseException e) {
                received[0] = e.getResponseBodyAsByteArray();
                throw e;
            }
            return received[0];
        }, null);
        return new Sent(reply, received[0] == null ? Optional.empty() : SessionState.of(received[0]));
    }

    /** The header with the login: stateless when {@code status} is null, else the start of a session. */
    private static String login(SupplierAccount account, String action, String status) {
        String created = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        return "<soapenv:Header>" + addressing(account, action)
                + "<link:TransactionFlowLink xmlns:link=\"http://wsdl.amadeus.com/2010/06/ws/Link_v1\"><link:Consumer>"
                + "<link:UniqueID>" + UUID.randomUUID() + "</link:UniqueID></link:Consumer></link:TransactionFlowLink>"
                + "<oas:Security xmlns:oas=\"" + WSSE_NS + "\"><oas:UsernameToken oas1:Id=\"UsernameToken-1\" "
                + "xmlns:oas1=\"" + WSU_NS + "\"><oas:Username>" + SoapXml.escape(field(account, USER))
                + "</oas:Username><oas:Nonce EncodingType=\"" + TOKEN_PROFILE
                + "oasis-200401-wss-soap-message-security-1.0#Base64Binary\">"
                + Base64.getEncoder().encodeToString(nonce) + "</oas:Nonce><oas:Password Type=\"" + TOKEN_PROFILE
                + "oasis-200401-wss-username-token-profile-1.0#PasswordDigest\">"
                + digest(nonce, created, account.credential(SECRET).orElseThrow()) + "</oas:Password>"
                + "<oas1:Created>" + created + "</oas1:Created></oas:UsernameToken></oas:Security>"
                + "<AMA_SecurityHostedUser xmlns=\"http://xml.amadeus.com/2010/06/Security_v1\"><UserID "
                + "AgentDutyCode=\"SU\" RequestorType=\"U\" PseudoCityCode=\"" + SoapXml.escape(field(account, OFFICE))
                + "\" POS_Type=\"1\"/></AMA_SecurityHostedUser>"
                + (status == null ? "" : "<awsse:Session TransactionStatusCode=\"" + status + "\" xmlns:awsse=\""
                + SESSION_NS + "\"/>")
                + "</soapenv:Header>";
    }

    /** The header of a call in a started session: {@code InSeries}, or {@code End} to sign out. */
    private static String inSeries(SupplierAccount account, String action, SessionState state, String status) {
        return "<soapenv:Header><awsse:Session TransactionStatusCode=\"" + status + "\" xmlns:awsse=\"" + SESSION_NS
                + "\"><awsse:SessionId>" + SoapXml.escape(state.id()) + "</awsse:SessionId><awsse:SequenceNumber>"
                + (state.sequence() + 1) + "</awsse:SequenceNumber><awsse:SecurityToken>"
                + SoapXml.escape(state.token()) + "</awsse:SecurityToken></awsse:Session>"
                + addressing(account, action) + "</soapenv:Header>";
    }

    private static String addressing(SupplierAccount account, String action) {
        return "<add:MessageID xmlns:add=\"" + ADDRESSING_NS + "\">" + UUID.randomUUID() + "</add:MessageID>"
                + "<add:Action xmlns:add=\"" + ADDRESSING_NS + "\">" + SoapXml.escape(field(account, action))
                + "</add:Action><add:To xmlns:add=\"" + ADDRESSING_NS + "\">" + SoapXml.escape(endpoint(account))
                + "</add:To>";
    }

    /** WS-Security password digest: Base64(SHA-1(nonce + created + SHA-1(password))), as legacy. */
    static String digest(byte[] nonce, String created, String password) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            byte[] hashedPassword = sha.digest(password.getBytes(StandardCharsets.UTF_8));
            sha.update(nonce);
            sha.update(created.getBytes(StandardCharsets.UTF_8));
            sha.update(hashedPassword);
            return Base64.getEncoder().encodeToString(sha.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is not available", e);
        }
    }

    private static String endpoint(SupplierAccount account) {
        return field(account, URL) + "/" + field(account, WSAP);
    }

    static String field(SupplierAccount account, String name) {
        return account.credential(name).orElseThrow().trim();
    }
}
