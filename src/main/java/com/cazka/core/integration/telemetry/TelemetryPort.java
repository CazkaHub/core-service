package com.cazka.core.integration.telemetry;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface TelemetryPort {

    void ingest(TelemetryIngestCommand command);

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

        public TelemetryIngestCommand() {}

        public UUID getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(UUID deviceId) {
            this.deviceId = deviceId;
        }

        public UUID getLockerId() {
            return lockerId;
        }

        public void setLockerId(UUID lockerId) {
            this.lockerId = lockerId;
        }

        public UUID getStationId() {
            return stationId;
        }

        public void setStationId(UUID stationId) {
            this.stationId = stationId;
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
}
