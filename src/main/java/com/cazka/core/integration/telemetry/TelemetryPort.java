package com.cazka.core.integration.telemetry;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

public interface TelemetryPort {

    void ingest(TelemetryIngestCommand command);

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class TelemetryIngestCommand {

        private UUID deviceId;
        private UUID lockerId;
        private UUID stationId;
        private UUID sessionId;
        private BigDecimal voltageV;
        private BigDecimal currentA;
        private BigDecimal powerW;
        private BigDecimal energyWh;
        private String readingType;
        private Instant recordedAt;
    }
}
