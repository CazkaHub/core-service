package com.cazka.core.tap.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class TelemetryEventRequest {

    @NotNull(message = "deviceId wajib diisi")
    private UUID deviceId;

    private UUID sessionId;

    @NotNull(message = "voltageV wajib diisi")
    @DecimalMin(value = "0.00", message = "voltageV tidak boleh negatif")
    private BigDecimal voltageV;

    @NotNull(message = "currentA wajib diisi")
    @DecimalMin(value = "0.000", message = "currentA tidak boleh negatif")
    private BigDecimal currentA;

    @NotNull(message = "powerW wajib diisi")
    @DecimalMin(value = "0.00", message = "powerW tidak boleh negatif")
    private BigDecimal powerW;

    @NotNull(message = "energyWh wajib diisi")
    @DecimalMin(value = "0.00", message = "energyWh tidak boleh negatif")
    private BigDecimal energyWh;

    private String readingType;

    private Instant recordedAt;

    public TelemetryEventRequest() {}

    public UUID getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(UUID deviceId) {
        this.deviceId = deviceId;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public void setSessionId(UUID sessionId) {
        this.sessionId = sessionId;
    }

    public BigDecimal getVoltageV() {
        return voltageV;
    }

    public void setVoltageV(BigDecimal voltageV) {
        this.voltageV = voltageV;
    }

    public BigDecimal getCurrentA() {
        return currentA;
    }

    public void setCurrentA(BigDecimal currentA) {
        this.currentA = currentA;
    }

    public BigDecimal getPowerW() {
        return powerW;
    }

    public void setPowerW(BigDecimal powerW) {
        this.powerW = powerW;
    }

    public BigDecimal getEnergyWh() {
        return energyWh;
    }

    public void setEnergyWh(BigDecimal energyWh) {
        this.energyWh = energyWh;
    }

    public String getReadingType() {
        return readingType;
    }

    public void setReadingType(String readingType) {
        this.readingType = readingType;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }
}
