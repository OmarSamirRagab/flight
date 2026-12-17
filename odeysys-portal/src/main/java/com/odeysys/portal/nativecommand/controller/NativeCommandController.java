package com.odeysys.portal.nativecommand.controller;

import com.odeysys.common.nativecommand.NativeCommandRepository.CredentialOption;
import com.odeysys.common.nativecommand.NativeCommandService;
import com.odeysys.common.nativecommand.NativeCommandService.Agent;
import com.odeysys.common.nativecommand.NativeCommandService.CommandResult;
import com.odeysys.portal.auth.model.PortalSessionUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Legacy {@code NativeCommandController}: a Galileo terminal for agents. A command can change bookings, so the console
 * has its own switch.
 */
@RestController
@RequestMapping("/v2/native-command")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.native-command.enabled", havingValue = "true")
public class NativeCommandController {

    private final NativeCommandService service;

    public record OpenRequest(@NotNull Integer credentialId) {}

    public record HostToken(String hostToken) {}

    public record SendRequest(@NotNull Integer credentialId, @NotBlank String hostToken, @NotBlank String command) {}

    public record CloseRequest(@NotNull Integer credentialId, @NotBlank String hostToken) {}

    @PostMapping("/open")
    public HostToken open(@AuthenticationPrincipal PortalSessionUser user, @Valid @RequestBody OpenRequest request) {
        return new HostToken(service.open(agent(user), request.credentialId()));
    }

    @PostMapping("/send")
    public CommandResult send(@AuthenticationPrincipal PortalSessionUser user,
                              @Valid @RequestBody SendRequest request) {
        return service.send(agent(user), request.credentialId(), request.hostToken(), request.command());
    }

    @PostMapping("/close")
    public void close(@AuthenticationPrincipal PortalSessionUser user, @Valid @RequestBody CloseRequest request) {
        service.close(agent(user), request.credentialId(), request.hostToken());
    }

    /** The frontend also sends {@code supplierId}; legacy never read it. */
    @GetMapping("/credentials/by-supplier")
    public List<CredentialOption> credentials(@AuthenticationPrincipal PortalSessionUser user) {
        return service.credentials(agent(user));
    }

    private static Agent agent(PortalSessionUser user) {
        return new Agent(user.getUserId(), user.getAgencyCode(), user.isNativeCommand());
    }
}
