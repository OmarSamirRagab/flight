package com.odeysys.gds.sabre;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Sabre Web Services: port of the session handling of legacy {@code SabreWSUtil.getSessionStartToken} and
 * {@code getSessionClose} with the headers of {@code SabreRequestUtil}. Every use opens its own session and closes it,
 * whatever happened in between; an account has few of them. Requests, answers, passwords and tokens are never logged.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class SabreClient {

    static final String SUPPLIER = "Sabre";

    /** Credential fields; the {@code _Action} ones hold the action name of each service. */
    static final String PCC = "IPCC";
    private static final String URL = "soap_endpoint_URL";
    private static final String OPEN = "SessionCreate_Action";
    private static final String CLOSE = "SessionClose_Action";
    private static final List<String> SESSION_FIELDS =
            List.of(URL, OPEN, CLOSE, PCC, "Domain", "plain_username", "plain_password");

    private final SabreSoap soap;

    /** No session: nothing was sent about the PNR. The message is safe to show and to log. */
    static final class SessionException extends RuntimeException {
        SessionException(String message) {
            super(message, null, false, false);
        }
    }

    /**
     * Opens a session; close it with try-with-resources.
     *
     * @param fields the credential fields the caller needs besides the session's own
     * @throws SessionException when the credential is incomplete or Sabre gives no session
     */
    Session open(SupplierAccount account, String... fields) {
        List<String> missing = Stream.concat(SESSION_FIELDS.stream(), Stream.of(fields))
                .filter(field -> account.credential(field).isEmpty()).toList();
        if (!missing.isEmpty()) {
            log.error("[SabreClient][open] credential {} has no {}", account.credentialId(), missing);
            throw new SessionException("The Sabre credential is not complete.");
        }
        String conversation = UUID.randomUUID().toString();
        String pos = "<POS><Source PseudoCityCode=\"" + SoapXml.escape(field(account, PCC)) + "\"/></POS>";
        SoapReply reply = send(account, envelope(account, OPEN, conversation, "<wsse:UsernameToken><wsse:Username>"
                        + SoapXml.escape(field(account, "plain_username")) + "</wsse:Username><wsse:Password>"
                        + SoapXml.escape(field(account, "plain_password")) + "</wsse:Password><Organization>"
                        + SoapXml.escape(field(account, PCC)) + "</Organization><Domain>"
                        + SoapXml.escape(field(account, "Domain")) + "</Domain></wsse:UsernameToken>",
                "<SessionCreateRQ>" + pos + "</SessionCreateRQ>"));
        String token = switch (reply) {
            case SoapReply.Answer answer -> token(answer.document());
            case SoapReply.Fault fault -> {
                log.warn("[SabreClient][open] credential {} refused: {}", account.credentialId(), fault.code());
                yield null;
            }
            case SoapReply.NoAnswer none -> {
                log.warn("[SabreClient][open] credential {} no session: {}", account.credentialId(), none.reason());
                yield null;
            }
        };
        if (token == null) {
            throw new SessionException("Sabre did not open a session, please try again.");
        }
        return new Session(account, conversation, token, "<SessionCloseRQ>" + pos + "</SessionCloseRQ>");
    }

    private static String token(Document document) {
        Optional<String> token = SoapXml.first(document, "BinarySecurityToken").map(Element::getTextContent)
                .map(String::trim).filter(t -> !t.isEmpty());
        return token.orElse(null);
    }

    /** One Sabre session (its AAA): calls see each other's changes, which only an end transaction keeps. */
    final class Session implements AutoCloseable {

        private final SupplierAccount account;
        private final String conversation;
        private final String token;
        private final String closeRequest;

        private Session(SupplierAccount account, String conversation, String token, String closeRequest) {
            this.account = account;
            this.conversation = conversation;
            this.token = token;
            this.closeRequest = closeRequest;
        }

        /**
         * Sent once.
         *
         * @param action credential field with the service's action name
         */
        SoapReply call(String action, String request) {
            return send(account, envelope(account, action, conversation, "<wsse:BinarySecurityToken valueType=\"String\""
                    + " EncodingType=\"wsse:Base64Binary\">" + SoapXml.escape(token) + "</wsse:BinarySecurityToken>",
                    request));
        }

        /** Never fails: the work of the session is done, and Sabre ends an idle session by itself. */
        @Override
        public void close() {
            try {
                if (!(call(CLOSE, closeRequest) instanceof SoapReply.Answer)) {
                    log.warn("[SabreClient][close] credential {} session not closed, it expires by itself",
                            account.credentialId());
                }
            } catch (RuntimeException e) {
                log.warn("[SabreClient][close] credential {} session not closed: {}", account.credentialId(),
                        e.getClass().getSimpleName());
            }
        }

        @Override
        public String toString() {
            return "Session[credential=" + account.credentialId() + "]";
        }
    }

    private SoapReply send(SupplierAccount account, String envelope) {
        return SoapReply.of(() -> soap.post(field(account, URL), account.connectTimeoutMs(), account.readTimeoutMs(),
                envelope), null);
    }

    private static String envelope(SupplierAccount account, String actionField, String conversation, String security,
                                   String request) {
        String action = SoapXml.escape(field(account, actionField));
        return "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " xmlns:mes=\"http://www.ebxml.org/namespaces/messageHeader\""
                + " xmlns:ns=\"http://webservices.sabre.com/sabreXML/2011/10\"><soapenv:Header>"
                + "<mes:MessageHeader mes:id=\"1\" mes:version=\"3.10\">"
                + "<mes:From><mes:PartyId type=\"urn:x12.org:IO5:01\">1212</mes:PartyId></mes:From>"
                + "<mes:To><mes:PartyId type=\"urn:x12.org:IO5:01\">2323</mes:PartyId></mes:To>"
                + "<mes:CPAId>" + SoapXml.escape(field(account, PCC)) + "</mes:CPAId>"
                + "<mes:ConversationId>" + conversation + "</mes:ConversationId>"
                + "<mes:Service mes:type=\"OTA\">OTA_" + action + "</mes:Service><mes:Action>" + action
                + "</mes:Action><mes:MessageData><mes:MessageId>" + UUID.randomUUID() + "</mes:MessageId>"
                + "<mes:Timestamp>" + Instant.now().truncatedTo(ChronoUnit.SECONDS) + "</mes:Timestamp>"
                + "</mes:MessageData></mes:MessageHeader>"
                + "<wsse:Security xmlns:wsse=\"http://schemas.xmlsoap.org/ws/2002/12/secext\">" + security
                + "</wsse:Security></soapenv:Header><soapenv:Body>" + request + "</soapenv:Body></soapenv:Envelope>";
    }

    static String field(SupplierAccount account, String name) {
        return account.credential(name).orElseThrow().trim();
    }
}
