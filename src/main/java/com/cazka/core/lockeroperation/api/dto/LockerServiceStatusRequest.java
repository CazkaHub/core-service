package com.cazka.core.lockeroperation.api.dto;

import jakarta.validation.constraints.NotBlank;

public class LockerServiceStatusRequest {

    @NotBlank(message = "status wajib diisi")
    private String status;

    private String reason;

    public LockerServiceStatusRequest() {}

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
