package com.odeysys.common.nativecommand;

import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.galileo.GalileoSoap;
import com.odeysys.common.nativecommand.NativeCommandRepository.CredentialOption;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The Galileo command console (terminal session over the Travelport Universal API): port of legacy
 * {@code GalileoPortalNativeCommandServiceImpl}. A command is sent once; commands are logged by their first characters
 * only, because they may carry passenger data.
 */
@Slf4j
@Service
public class NativeCommandService {

    static final String NOT_AUTHORIZED = "Not authorized";
    static final String CREDENTIAL_NOT_AVAILABLE = "The requested credential is not available for this agency";
    static final String RESTRICTED = "Command is restricted!";
    static final String TRY_AGAIN = "Something went wrong while processing your request. Please try again.";
    static final String NO_ANSWER = "Galileo did not answer. The command may have been executed: check before sending "
            + "it again.";
    static final String NO_TOKEN = "HostToken missing in CreateTerminalSessionRsp";
    private static final String SESSION_ERROR = "Session error: ";
    private static final String SERVICE = "TerminalService";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int LOGGED_LENGTH = 6;
    private static final List<String> FIELDS = List.of("userName", "password", "PCC", "targetBranch");

    private final NativeCommandRepository repository;
    private final SupplierAccountRepository accounts;
    private final GalileoSoap soap;
    private final String url;

    public NativeCommandService(NativeCommandRepository repository, SupplierAccountRepository accounts,
                                GalileoSoap soap, @Value("${odeysys.galileo.native-command-url:}") String url) {
        this.repository = repository;
        this.accounts = accounts;
        this.soap = soap;
        this.url = url.trim().replaceAll("/+$", "");
    }

    /** @param consoleEnabled the agency may use the console ({@code NATIVE_COMMAND_CONSOLE_IS_ENABLED}) */
    public record Agent(int userId, String agencyCode, boolean consoleEnabled) {}

    /** Legacy {@code NativeCommandResponseDto}. */
    public record CommandResult(boolean success, String errorMessage, List<String> lines) {}

    public List<CredentialOption> credentials(Agent agent) {
        checkConsole(agent);
        return repository.credentials(agent.agencyCode());
    }

    /** Opens a terminal session; @return its host token */
    public String open(Agent agent, int credentialId) {
        SupplierAccount account = account(agent, credentialId);
        Document answer = call(agent, account, "CONNECT", "CreateTerminalSessionReq", " Host=\"1G\"", "");
        return GalileoSoap.first(answer, "HostToken").map(Element::getTextContent).map(String::trim)
                .filter(token -> !token.isEmpty()).orElseThrow(() -> LegacyApiException.serverError(NO_TOKEN));
    }

    public CommandResult send(Agent agent, int credentialId, String hostToken, String command) {
        SupplierAccount account = account(agent, credentialId);
        String text = command.trim();
        if (isRestricted(text, agent.agencyCode())) {
            log.warn("[NativeCommandService][send] user={} restricted command {}", agent.userId(), shortened(text));
            throw LegacyApiException.conflict(RESTRICTED);
        }
        Document answer = call(agent, account, shortened(text), "TerminalReq",
                " TraceId=\"" + UUID.randomUUID().toString().replace("-", "") + "\"",
                token(hostToken) + "<ter:TerminalCommand>" + GalileoSoap.escape(text) + "</ter:TerminalCommand>");
        return new CommandResult(true, null, GalileoSoap.all(answer, "Text").stream().map(Element::getTextContent)
                .toList());
    }

    /** Closes the session; one Galileo already ended counts as closed. */
    public void close(Agent agent, int credentialId, String hostToken) {
        SupplierAccount account = account(agent, credentialId);
        try {
            call(agent, account, "DISCONNECT", "EndTerminalSessionReq", "", token(hostToken));
        } catch (LegacyApiException e) {
            if (e.getStatus() != 401 || !e.getMessage().startsWith(SESSION_ERROR)) {
                throw e;
            }
        }
    }

    /** Each entry of the line: Galileo runs several entries joined with "|", legacy checked only the first. */
    private boolean isRestricted(String command, String agencyCode) {
        for (String entry : command.split("[|\\r\\n]+")) {
            if (!entry.isBlank() && repository.isRestricted(entry.trim(), agencyCode)) {
                return true;
            }
        }
        return false;
    }

    private static void checkConsole(Agent agent) {
        if (!agent.consoleEnabled() || agent.agencyCode() == null) {
            throw new LegacyErrorModelException(401, NOT_AUTHORIZED);
        }
    }

    private SupplierAccount account(Agent agent, int credentialId) {
        checkConsole(agent);
        if (repository.credentials(agent.agencyCode()).stream().noneMatch(c -> c.id() == credentialId)) {
            log.warn("[NativeCommandService][account] user={} refused credential={}", agent.userId(), credentialId);
            throw new ForbiddenException(CREDENTIAL_NOT_AVAILABLE);
        }
        SupplierAccount account = accounts.findAccount(credentialId).orElse(null);
        if (url.isEmpty() || account == null || FIELDS.stream().anyMatch(f -> account.credential(f).isEmpty())) {
            log.error("[NativeCommandService][account] credential={} or the service url is not configured",
                    credentialId);
            throw LegacyApiException.serverError(TRY_AGAIN);
        }
        return account;
    }

    private static String token(String hostToken) {
        return "<com:HostToken Host=\"1G\">" + GalileoSoap.escape(hostToken) + "</com:HostToken>";
    }

    private Document call(Agent agent, SupplierAccount account, String action, String request, String attributes,
                          String body) {
        String envelope = "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " xmlns:ter=\"http://www.travelport.com/schema/terminal_v33_0\""
                + " xmlns:com=\"http://www.travelport.com/schema/common_v33_0\"><soapenv:Header/><soapenv:Body><ter:"
                + request + " AuthorizedBy=\"" + GalileoSoap.authorizedBy(account.credential("PCC").orElseThrow())
                + "\" TargetBranch=\"" + GalileoSoap.escape(account.credential("targetBranch").orElseThrow()) + "\""
                + attributes + "><com:BillingPointOfSaleInfo OriginApplication=\"uAPI\"/>" + body + "</ter:" + request
                + "></soapenv:Body></soapenv:Envelope>";
        log.info("[NativeCommandService][call] user={} credential={} {}", agent.userId(), account.credentialId(),
                action);
        byte[] answer;
        try {
            answer = soap.post(new GalileoSoap.Access(url + "/" + SERVICE, account.credential("userName").orElseThrow(),
                    account.credential("password").orElseThrow(), CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS), null, envelope);
        } catch (HttpClientErrorException e) {
            log.warn("[NativeCommandService][call] credential={} HTTP {}", account.credentialId(), e.getStatusCode());
            throw new LegacyErrorModelException(e.getStatusCode().value(), TRY_AGAIN);
        } catch (RestClientResponseException e) {
            // A SOAP fault comes with HTTP 500; anything else may be a proxy that gave up after the command ran.
            answer = e.getResponseBodyAsByteArray();
            if (GalileoSoap.parse(answer).isEmpty()) {
                log.error("[NativeCommandService][call] user={} credential={} {} OUTCOME UNKNOWN: HTTP {}",
                        agent.userId(), account.credentialId(), action, e.getStatusCode());
                throw LegacyApiException.serverError(NO_ANSWER);
            }
        } catch (RestClientException e) {
            log.error("[NativeCommandService][call] user={} credential={} {} OUTCOME UNKNOWN: {}", agent.userId(),
                    account.credentialId(), action, e.getMessage());
            throw LegacyApiException.serverError(NO_ANSWER);
        }
        Document document = GalileoSoap.parse(answer)
                .orElseThrow(() -> LegacyApiException.serverError(TRY_AGAIN));
        error(document).ifPresent(message -> {
            log.warn("[NativeCommandService][call] credential={} {}: {}", account.credentialId(), action, message);
            throw failure(message);
        });
        return document;
    }

    /** Legacy {@code extractSoapError}: a fault or an {@code Error} element with its text. */
    private static Optional<String> error(Document document) {
        if (GalileoSoap.first(document, "Fault").isEmpty() && GalileoSoap.first(document, "Error").isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(GalileoSoap.first(document, "faultstring").or(() -> GalileoSoap.first(document, "Message"))
                .map(Element::getTextContent).filter(text -> !text.isBlank()).orElse("Unknown SOAP error"));
    }

    private static LegacyApiException failure(String message) {
        if (message.contains("Could not locate Session Token") || message.contains("Session May Have Timed Out")) {
            return new LegacyApiException(401, SESSION_ERROR + message);
        }
        if (message.contains("Invalid Branch") || message.contains("Authentication Failed")
                || message.contains("Invalid Sign")) {
            return new LegacyApiException(401, "Authentication failed: " + message);
        }
        return LegacyApiException.serverError("Supplier error: " + message);
    }

    private static String shortened(String command) {
        String plain = command.replaceAll("\\p{Cntrl}", " ");
        return plain.length() <= LOGGED_LENGTH ? plain : plain.substring(0, LOGGED_LENGTH) + "...";
    }
}
