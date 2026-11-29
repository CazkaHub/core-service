package com.cazka.core.integration.analytics;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface AnalyticsPort {

    void ingestCompletedSession(CompletedSessionFact fact);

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

        public CompletedSessionFact() {}

        public UUID getSessionId() {
            return sessionId;
        }

        public void setSessionId(UUID sessionId) {
            this.sessionId = sessionId;
        }

        public UUID getStationId() {
            return stationId;
        }

        public void setStationId(UUID stationId) {
            this.stationId = stationId;
        }

        public UUID getLockerId() {
            return lockerId;
        }

        public void setLockerId(UUID lockerId) {
            this.lockerId = lockerId;
        }

        public UUID getCardId() {
            return cardId;
        }

        public void setCardId(UUID cardId) {
            this.cardId = cardId;
        }

        public int getDurationSeconds() {
            return durationSeconds;
        }

        public void setDurationSeconds(int durationSeconds) {
            this.durationSeconds = durationSeconds;
        }

        public BigDecimal getTotalEnergyWh() {
            return totalEnergyWh;
        }

        public void setTotalEnergyWh(BigDecimal totalEnergyWh) {
            this.totalEnergyWh = totalEnergyWh;
        }

        public long getTotalCostRp() {
            return totalCostRp;
        }

        public void setTotalCostRp(long totalCostRp) {
            this.totalCostRp = totalCostRp;
        }

        public long getEstimatedPlnCostRp() {
            return estimatedPlnCostRp;
        }

        public void setEstimatedPlnCostRp(long estimatedPlnCostRp) {
            this.estimatedPlnCostRp = estimatedPlnCostRp;
        }

        public Instant getCompletedAt() {
            return completedAt;
        }

        public void setCompletedAt(Instant completedAt) {
            this.completedAt = completedAt;
        }
    }
}
