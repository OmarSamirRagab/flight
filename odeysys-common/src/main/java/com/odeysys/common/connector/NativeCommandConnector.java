package com.odeysys.common.connector;

import java.util.List;

/**
 * The agents' command console (a GDS terminal session). At most one is installed; without it the console answers that
 * it is not available. Implementations check the agent's right to the console and to the credential, and refuse
 * restricted commands.
 */
public interface NativeCommandConnector {

    /** @param consoleEnabled the agency may use the console ({@code NATIVE_COMMAND_CONSOLE_IS_ENABLED}) */
    record Agent(int userId, String agencyCode, boolean consoleEnabled) {}

    /** Legacy {@code IdNameDto}. */
    record CredentialOption(Integer id, String name) {}

    /** Legacy {@code NativeCommandResponseDto}. */
    record CommandResult(boolean success, String errorMessage, List<String> lines) {}

    List<CredentialOption> credentials(Agent agent);

    /** Opens a terminal session; @return its host token */
    String open(Agent agent, int credentialId);

    /** Sent once; the answer's lines. */
    CommandResult send(Agent agent, int credentialId, String hostToken, String command);

    void close(Agent agent, int credentialId, String hostToken);
}
