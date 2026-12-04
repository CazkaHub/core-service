package com.cazka.core.tap.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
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
}
