package com.odeysys.portal.supplier.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"supplierName", "supplierId"})
public record SupplierOption(String supplierName, Integer supplierId) {
}
