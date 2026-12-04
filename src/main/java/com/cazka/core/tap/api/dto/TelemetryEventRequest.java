package com.cazka.core.tap.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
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
}
