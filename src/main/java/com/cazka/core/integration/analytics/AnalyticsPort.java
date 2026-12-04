package com.cazka.core.integration.analytics;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

public interface AnalyticsPort {

    void ingestCompletedSession(CompletedSessionFact fact);

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class CompletedSessionFact {

        private UUID sessionId;
        private UUID stationId;
        private UUID lockerId;
        private UUID cardId;
        private int durationSeconds;
        private BigDecimal totalEnergyWh;
        private long totalCostRp;
        private long estimatedPlnCostRp;
        private Instant completedAt;
    }
}
