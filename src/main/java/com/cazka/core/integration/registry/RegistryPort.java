package com.cazka.core.integration.registry;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

public interface RegistryPort {

    Optional<DeviceContextDto> resolveDeviceContext(UUID deviceId);

    Optional<LockerActiveDeviceDto> resolveActiveDeviceByLocker(UUID lockerId);

    LockerServiceStatusUpdateResult updateLockerServiceStatus(
            UUID lockerId, String status, String reason, UUID actorUserId);

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class DeviceContextDto {

        private UUID deviceId;
        private String deviceStatus;
        private UUID lockerId;
        private String lockerLabel;
        private String lockerStatus;
        private UUID stationId;
        private String stationName;
        private String stationStatus;

        @JsonProperty("isAllowedToTransact")
        private boolean allowedToTransact;

        private String rejectionCode;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    class LockerActiveDeviceDto {

        private UUID lockerId;
        private UUID deviceId;
        private String deviceStatus;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor(onConstructor_ = @JsonCreator)
    @AllArgsConstructor
    class LockerServiceStatusUpdateResult {

        private UUID lockerId;
        private String status;
        private String outOfServiceReason;
        private Instant updatedAt;
    }
}
