package com.cazka.core.integration.session;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

public interface SessionPort {

    SessionContextDto checkContext(String cardUidHash, UUID cardId, UUID lockerId);

    StartSessionResultDto startSession(StartSessionCommand command);

    CompleteSessionResultDto completeSession(UUID sessionId, CompleteSessionCommand command);

    CompleteSessionResultDto forceCloseSession(UUID sessionId);

    void recordHardwareEvent(HardwareEventCommand command);

    void recordTapEvent(TapEventRecordCommand command);

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class SessionContextDto {

        private String determinedAction;
        private boolean canProceed;
        private String rejectionCode;
        private ActiveSessionDto activeSession;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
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
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class StartSessionCommand {

        private UUID cardId;
        private String cardUidHash;
        private UUID stationId;
        private UUID lockerId;
        private UUID deviceId;
        private UUID tariffId;
        private String idempotencyKey;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    class StartSessionResultDto {

        private UUID sessionId;
        private String status;
        private Instant startTime;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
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
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    class CompleteSessionResultDto {

        private UUID sessionId;
        private String status;
        private int durationSeconds;
        private long totalCostRp;
        private Instant endTime;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class HardwareEventCommand {

        private UUID lockerId;
        private UUID stationId;
        private UUID deviceId;
        private String doorState;
        private String lockState;
        private String relayState;
        private BigDecimal initialMeterWh;
        private Instant occurredAt;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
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
    }
}
