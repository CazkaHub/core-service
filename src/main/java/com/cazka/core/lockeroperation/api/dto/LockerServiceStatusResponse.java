package com.cazka.core.lockeroperation.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class LockerServiceStatusResponse {

    private final UUID lockerId;
    private final String status;
    private final String reason;
    private final boolean mqttCommandSent;
    private final Instant updatedAt;

    public LockerServiceStatusResponse(
            UUID lockerId,
            String status,
            String reason,
            boolean mqttCommandSent,
            Instant updatedAt) {
        this.lockerId = lockerId;
        this.status = status;
        this.reason = reason;
        this.mqttCommandSent = mqttCommandSent;
        this.updatedAt = updatedAt;
    }

    public UUID getLockerId() {
        return lockerId;
    }

    public String getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public boolean isMqttCommandSent() {
        return mqttCommandSent;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
