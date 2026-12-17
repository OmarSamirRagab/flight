package com.odeysys.admin.userlock.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.userlock.dto.UserLockResponse;
import com.odeysys.admin.userlock.service.UserLockService;
import com.odeysys.common.security.LoginAttemptService.LoginLockStoreUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Locked-out staff and agents; same paths and bodies as legacy {@code UserLockManagerControllerV2}. */
@Slf4j
@RestController
@RequestMapping("/Admin2/UserLockManager")
@RequiredArgsConstructor
public class UserLockController {

    private final UserLockService userLockService;

    @GetMapping("/checkStatus")
    public UserLockResponse checkStatus(@AuthenticationPrincipal AdminSessionUser user, @RequestParam int id) {
        return userLockService.check(user, id);
    }

    /** The frontend also sends a body, which legacy never read. */
    @PatchMapping("/unlockUser")
    public UserLockResponse unlock(@AuthenticationPrincipal AdminSessionUser user, @RequestParam int id) {
        return userLockService.unlock(user, id);
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    UserLockResponse redisDown(LoginLockStoreUnavailableException e) {
        log.error("[UserLockController][redisDown] lock store unavailable", e);
        return new UserLockResponse(3, "Internal Server Error");
    }
}
