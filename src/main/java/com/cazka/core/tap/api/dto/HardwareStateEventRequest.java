package com.cazka.core.tap.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class HardwareStateEventRequest {

    @NotNull(message = "deviceId wajib diisi")
    private UUID deviceId;

    @NotBlank(message = "doorState wajib diisi")
    private String doorState;

    @NotBlank(message = "lockState wajib diisi")
    private String lockState;

    @NotBlank(message = "relayState wajib diisi")
    private String relayState;

    private String triggerEvent;

    private BigDecimal initialMeterWh;

    private Instant occurredAt;

    public HardwareStateEventRequest() {}

    public UUID getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(UUID deviceId) {
        this.deviceId = deviceId;
    }

    public String getDoorState() {
        return doorState;
    }

    public void setDoorState(String doorState) {
        this.doorState = doorState;
    }

    public String getLockState() {
        return lockState;
    }

    public void setLockState(String lockState) {
        this.lockState = lockState;
    }

    public String getRelayState() {
        return relayState;
    }

    public void setRelayState(String relayState) {
        this.relayState = relayState;
    }

    public String getTriggerEvent() {
        return triggerEvent;
    }

    public void setTriggerEvent(String triggerEvent) {
        this.triggerEvent = triggerEvent;
    }

    public BigDecimal getInitialMeterWh() {
        return initialMeterWh;
    }

    public void setInitialMeterWh(BigDecimal initialMeterWh) {
        this.initialMeterWh = initialMeterWh;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }
}
