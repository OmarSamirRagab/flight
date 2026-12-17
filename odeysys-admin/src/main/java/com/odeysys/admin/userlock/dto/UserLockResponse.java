package com.odeysys.admin.userlock.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Legacy {@code UnlockUserResponse}. The meaning of {@code status} depends on the call: for a check 1 is locked and 0
 * not locked, for an unlock 1 is done and 0 nothing to do; 3 is always a failure.
 */
@JsonPropertyOrder({"status", "message"})
public record UserLockResponse(int status, String message) {
}
