package com.cazka.core.tap.api.dto;

import jakarta.validation.constraints.NotBlank;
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
}
