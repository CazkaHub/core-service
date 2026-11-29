package com.cazka.core.manualoverride.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class ManualUnlockResponse {

    private final String commandId;
    private final UUID lockerId;
    private final UUID deviceId;
    private final String action;
    private final UUID forceClosedSessionId;
    private final Instant sentAt;

    public ManualUnlockResponse(
            String commandId,
            UUID lockerId,
            UUID deviceId,
            String action,
            UUID forceClosedSessionId,
            Instant sentAt) {
        this.commandId = commandId;
        this.lockerId = lockerId;
        this.deviceId = deviceId;
        this.action = action;
        this.forceClosedSessionId = forceClosedSessionId;
        this.sentAt = sentAt;
    }

    public String getCommandId() {
        return commandId;
    }

    public UUID getLockerId() {
        return lockerId;
    }

    public UUID getDeviceId() {
        return deviceId;
    }

    public String getAction() {
        return action;
    }

    public UUID getForceClosedSessionId() {
        return forceClosedSessionId;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
