package com.cazka.core.tap.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class TapEventRequest {

    @NotNull(message = "deviceId wajib diisi")
    private UUID deviceId;

    @NotBlank(message = "cardUidHash wajib diisi")
    @Size(max = 128, message = "cardUidHash maksimal 128 karakter")
    private String cardUidHash;

    @NotBlank(message = "idempotencyKey wajib diisi")
    @Size(max = 100, message = "idempotencyKey maksimal 100 karakter")
    private String idempotencyKey;

    private BigDecimal currentEnergyWh;

    private Instant occurredAt;

    public TapEventRequest() {}

    public UUID getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(UUID deviceId) {
        this.deviceId = deviceId;
    }

    public String getCardUidHash() {
        return cardUidHash;
    }

    public void setCardUidHash(String cardUidHash) {
        this.cardUidHash = cardUidHash;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public BigDecimal getCurrentEnergyWh() {
        return currentEnergyWh;
    }

    public void setCurrentEnergyWh(BigDecimal currentEnergyWh) {
        this.currentEnergyWh = currentEnergyWh;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }
}
