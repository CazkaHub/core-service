package com.cazka.core.integration.session;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface SessionPort {

    SessionContextDto checkContext(String cardUidHash, UUID cardId, UUID lockerId);

    StartSessionResultDto startSession(StartSessionCommand command);

    CompleteSessionResultDto completeSession(UUID sessionId, CompleteSessionCommand command);

    CompleteSessionResultDto forceCloseSession(UUID sessionId);

    void recordHardwareEvent(HardwareEventCommand command);

    void recordTapEvent(TapEventRecordCommand command);

    class SessionContextDto {

        private String determinedAction;
        private boolean canProceed;
        private String rejectionCode;
        private ActiveSessionDto activeSession;

        public SessionContextDto() {}

        public String getDeterminedAction() {
            return determinedAction;
        }

        public void setDeterminedAction(String determinedAction) {
            this.determinedAction = determinedAction;
        }

        public boolean isCanProceed() {
            return canProceed;
        }

        public void setCanProceed(boolean canProceed) {
            this.canProceed = canProceed;
        }

        public String getRejectionCode() {
            return rejectionCode;
        }

        public void setRejectionCode(String rejectionCode) {
            this.rejectionCode = rejectionCode;
        }

        public ActiveSessionDto getActiveSession() {
            return activeSession;
        }

        public void setActiveSession(ActiveSessionDto activeSession) {
            this.activeSession = activeSession;
        }
    }

    class ActiveSessionDto {

        private UUID sessionId;
        private String status;
        private UUID stationId;
        private UUID lockerId;
        private UUID deviceId;
        private UUID tariffId;
        private UUID cardId;
        private Instant startTime;
        private Instant rentalStartedAt;
        private Instant energyStartedAt;
        private BigDecimal initialMeterWh;

        public ActiveSessionDto() {}

        public UUID getSessionId() {
            return sessionId;
        }

        public void setSessionId(UUID sessionId) {
            this.sessionId = sessionId;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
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

        public UUID getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(UUID deviceId) {
            this.deviceId = deviceId;
        }

        public UUID getTariffId() {
            return tariffId;
        }

        public void setTariffId(UUID tariffId) {
            this.tariffId = tariffId;
        }

        public UUID getCardId() {
            return cardId;
        }

        public void setCardId(UUID cardId) {
            this.cardId = cardId;
        }

        public Instant getStartTime() {
            return startTime;
        }

        public void setStartTime(Instant startTime) {
            this.startTime = startTime;
        }

        public Instant getRentalStartedAt() {
            return rentalStartedAt;
        }

        public void setRentalStartedAt(Instant rentalStartedAt) {
            this.rentalStartedAt = rentalStartedAt;
        }

        public Instant getEnergyStartedAt() {
            return energyStartedAt;
        }

        public void setEnergyStartedAt(Instant energyStartedAt) {
            this.energyStartedAt = energyStartedAt;
        }

        public BigDecimal getInitialMeterWh() {
            return initialMeterWh;
        }

        public void setInitialMeterWh(BigDecimal initialMeterWh) {
            this.initialMeterWh = initialMeterWh;
        }
    }

    class StartSessionCommand {

        private UUID cardId;
        private String cardUidHash;
        private UUID stationId;
        private UUID lockerId;
        private UUID deviceId;
        private UUID tariffId;
        private String idempotencyKey;

        public StartSessionCommand() {}

        public UUID getCardId() {
            return cardId;
        }

        public void setCardId(UUID cardId) {
            this.cardId = cardId;
        }

        public String getCardUidHash() {
            return cardUidHash;
        }

        public void setCardUidHash(String cardUidHash) {
            this.cardUidHash = cardUidHash;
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

        public UUID getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(UUID deviceId) {
            this.deviceId = deviceId;
        }

        public UUID getTariffId() {
            return tariffId;
        }

        public void setTariffId(UUID tariffId) {
            this.tariffId = tariffId;
        }

        public String getIdempotencyKey() {
            return idempotencyKey;
        }

        public void setIdempotencyKey(String idempotencyKey) {
            this.idempotencyKey = idempotencyKey;
        }
    }

    class StartSessionResultDto {

        private UUID sessionId;
        private String status;
        private Instant startTime;

        public StartSessionResultDto() {}

        public StartSessionResultDto(UUID sessionId, String status, Instant startTime) {
            this.sessionId = sessionId;
            this.status = status;
            this.startTime = startTime;
        }

        public UUID getSessionId() {
            return sessionId;
        }

        public void setSessionId(UUID sessionId) {
            this.sessionId = sessionId;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public Instant getStartTime() {
            return startTime;
        }

        public void setStartTime(Instant startTime) {
            this.startTime = startTime;
        }
    }

    class CompleteSessionCommand {

        private Instant endTime;
        private BigDecimal finalMeterWh;
        private Instant finalMeterRecordedAt;
        private BigDecimal totalEnergyWh;
        private int durationSeconds;
        private long baseCostRp;
        private long rentalCostRp;
        private long energyCostRp;
        private long totalCostRp;
        private long estimatedPlnCostRp;
        private String idempotencyKey;
        private String cardUidHash;

        public CompleteSessionCommand() {}

        public Instant getEndTime() {
            return endTime;
        }

        public void setEndTime(Instant endTime) {
            this.endTime = endTime;
        }

        public BigDecimal getFinalMeterWh() {
            return finalMeterWh;
        }

        public void setFinalMeterWh(BigDecimal finalMeterWh) {
            this.finalMeterWh = finalMeterWh;
        }

        public Instant getFinalMeterRecordedAt() {
            return finalMeterRecordedAt;
        }

        public void setFinalMeterRecordedAt(Instant finalMeterRecordedAt) {
            this.finalMeterRecordedAt = finalMeterRecordedAt;
        }

        public BigDecimal getTotalEnergyWh() {
            return totalEnergyWh;
        }

        public void setTotalEnergyWh(BigDecimal totalEnergyWh) {
            this.totalEnergyWh = totalEnergyWh;
        }

        public int getDurationSeconds() {
            return durationSeconds;
        }

        public void setDurationSeconds(int durationSeconds) {
            this.durationSeconds = durationSeconds;
        }

        public long getBaseCostRp() {
            return baseCostRp;
        }

        public void setBaseCostRp(long baseCostRp) {
            this.baseCostRp = baseCostRp;
        }

        public long getRentalCostRp() {
            return rentalCostRp;
        }

        public void setRentalCostRp(long rentalCostRp) {
            this.rentalCostRp = rentalCostRp;
        }

        public long getEnergyCostRp() {
            return energyCostRp;
        }

        public void setEnergyCostRp(long energyCostRp) {
            this.energyCostRp = energyCostRp;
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

        public String getIdempotencyKey() {
            return idempotencyKey;
        }

        public void setIdempotencyKey(String idempotencyKey) {
            this.idempotencyKey = idempotencyKey;
        }

        public String getCardUidHash() {
            return cardUidHash;
        }

        public void setCardUidHash(String cardUidHash) {
            this.cardUidHash = cardUidHash;
        }
    }

    class CompleteSessionResultDto {

        private UUID sessionId;
        private String status;
        private int durationSeconds;
        private long totalCostRp;
        private Instant endTime;

        public CompleteSessionResultDto() {}

        public CompleteSessionResultDto(
                UUID sessionId,
                String status,
                int durationSeconds,
                long totalCostRp,
                Instant endTime) {
            this.sessionId = sessionId;
            this.status = status;
            this.durationSeconds = durationSeconds;
            this.totalCostRp = totalCostRp;
            this.endTime = endTime;
        }

        public UUID getSessionId() {
            return sessionId;
        }

        public void setSessionId(UUID sessionId) {
            this.sessionId = sessionId;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public int getDurationSeconds() {
            return durationSeconds;
        }

        public void setDurationSeconds(int durationSeconds) {
            this.durationSeconds = durationSeconds;
        }

        public long getTotalCostRp() {
            return totalCostRp;
        }

        public void setTotalCostRp(long totalCostRp) {
            this.totalCostRp = totalCostRp;
        }

        public Instant getEndTime() {
            return endTime;
        }

        public void setEndTime(Instant endTime) {
            this.endTime = endTime;
        }
    }

    class HardwareEventCommand {

        private UUID lockerId;
        private UUID stationId;
        private UUID deviceId;
        private String doorState;
        private String lockState;
        private String relayState;
        private BigDecimal initialMeterWh;
        private Instant occurredAt;

        public HardwareEventCommand() {}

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

    class TapEventRecordCommand {

        private UUID deviceId;
        private UUID lockerId;
        private UUID stationId;
        private String cardUidHash;
        private UUID cardId;
        private String tapType;
        private String result;
        private String message;
        private String idempotencyKey;

        public TapEventRecordCommand() {}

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

        public String getCardUidHash() {
            return cardUidHash;
        }

        public void setCardUidHash(String cardUidHash) {
            this.cardUidHash = cardUidHash;
        }

        public UUID getCardId() {
            return cardId;
        }

        public void setCardId(UUID cardId) {
            this.cardId = cardId;
        }

        public String getTapType() {
            return tapType;
        }

        public void setTapType(String tapType) {
            this.tapType = tapType;
        }

        public String getResult() {
            return result;
        }

        public void setResult(String result) {
            this.result = result;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public String getIdempotencyKey() {
            return idempotencyKey;
        }

        public void setIdempotencyKey(String idempotencyKey) {
            this.idempotencyKey = idempotencyKey;
        }
    }
}
