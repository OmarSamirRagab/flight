package com.odeysys.admin.agency.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"statusMessage", "success"})
public record AgencyApprovalResult(String statusMessage, boolean success) {
}
