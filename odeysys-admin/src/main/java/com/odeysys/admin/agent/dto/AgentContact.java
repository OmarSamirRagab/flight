package com.odeysys.admin.agent.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Legacy {@code EditUserContactsDTO}, read and sent back by the edit page. {@code mobileNo} is
 * {@code <phoneCode>-<number>}; when changing an agent only the e-mail and the phone are used.
 */
@JsonPropertyOrder({"id", "firstName", "mobileNo", "email", "phoneCode"})
public record AgentContact(Integer id, String firstName, String mobileNo, String email, String phoneCode) {
}
