package com.cazka.core.integration.registry;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RegistryPort {

    Optional<DeviceContextDto> resolveDeviceContext(UUID deviceId);

    Optional<LockerActiveDeviceDto> resolveActiveDeviceByLocker(UUID lockerId);

    LockerServiceStatusUpdateResult updateLockerServiceStatus(
            UUID lockerId, String status, String reason, UUID actorUserId);

    class DeviceContextDto {

        private UUID deviceId;
        private String deviceStatus;
        private UUID lockerId;
        private String lockerLabel;
        private String lockerStatus;
        private UUID stationId;
        private String stationName;
        private String stationStatus;
        private boolean isAllowedToTransact;
        private String rejectionCode;

        public DeviceContextDto() {}

        public UUID getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(UUID deviceId) {
            this.deviceId = deviceId;
        }

        public String getDeviceStatus() {
            return deviceStatus;
        }

        public void setDeviceStatus(String deviceStatus) {
            this.deviceStatus = deviceStatus;
        }

        public UUID getLockerId() {
            return lockerId;
        }

        public void setLockerId(UUID lockerId) {
            this.lockerId = lockerId;
        }

        public String getLockerLabel() {
            return lockerLabel;
        }

        public void setLockerLabel(String lockerLabel) {
            this.lockerLabel = lockerLabel;
        }

        public String getLockerStatus() {
            return lockerStatus;
        }

        public void setLockerStatus(String lockerStatus) {
            this.lockerStatus = lockerStatus;
        }

        public UUID getStationId() {
            return stationId;
        }

        public void setStationId(UUID stationId) {
            this.stationId = stationId;
        }

        public String getStationName() {
            return stationName;
        }

        public void setStationName(String stationName) {
            this.stationName = stationName;
        }

        public String getStationStatus() {
            return stationStatus;
        }

        public void setStationStatus(String stationStatus) {
            this.stationStatus = stationStatus;
        }

        @JsonProperty("isAllowedToTransact")
        public boolean isAllowedToTransact() {
            return isAllowedToTransact;
        }

        @JsonProperty("isAllowedToTransact")
        public void setAllowedToTransact(boolean allowedToTransact) {
            isAllowedToTransact = allowedToTransact;
        }

        public String getRejectionCode() {
            return rejectionCode;
        }

        public void setRejectionCode(String rejectionCode) {
            this.rejectionCode = rejectionCode;
        }
    }

    class LockerActiveDeviceDto {

        private UUID lockerId;
        private UUID deviceId;
        private String deviceStatus;

        public LockerActiveDeviceDto() {}

        public LockerActiveDeviceDto(UUID lockerId, UUID deviceId, String deviceStatus) {
            this.lockerId = lockerId;
            this.deviceId = deviceId;
            this.deviceStatus = deviceStatus;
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

        public String getDeviceStatus() {
            return deviceStatus;
        }

        public void setDeviceStatus(String deviceStatus) {
            this.deviceStatus = deviceStatus;
        }
    }

    class LockerServiceStatusUpdateResult {

        private UUID lockerId;
        private String status;
        private String outOfServiceReason;
        private Instant updatedAt;

        public LockerServiceStatusUpdateResult() {}

        public LockerServiceStatusUpdateResult(
                UUID lockerId, String status, String outOfServiceReason, Instant updatedAt) {
            this.lockerId = lockerId;
            this.status = status;
            this.outOfServiceReason = outOfServiceReason;
            this.updatedAt = updatedAt;
        }

        public UUID getLockerId() {
            return lockerId;
        }

        public void setLockerId(UUID lockerId) {
            this.lockerId = lockerId;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public String getOutOfServiceReason() {
            return outOfServiceReason;
        }

        public void setOutOfServiceReason(String outOfServiceReason) {
            this.outOfServiceReason = outOfServiceReason;
        }

        public Instant getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(Instant updatedAt) {
            this.updatedAt = updatedAt;
        }
    }
}
