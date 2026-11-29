package com.cazka.core.lockeroperation.application;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.integration.device.DeviceMessagingPort;
import com.cazka.core.integration.registry.RegistryPort;
import com.cazka.core.integration.session.SessionPort;
import com.cazka.core.lockeroperation.api.dto.LockerServiceStatusRequest;
import com.cazka.core.lockeroperation.api.dto.LockerServiceStatusResponse;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class LockerServiceStatusUseCase {

    private static final Logger log = LoggerFactory.getLogger(LockerServiceStatusUseCase.class);

    private final RegistryPort registryPort;
    private final SessionPort sessionPort;
    private final DeviceMessagingPort deviceMessagingPort;
    private final Clock clock;

    public LockerServiceStatusUseCase(
            RegistryPort registryPort,
            SessionPort sessionPort,
            DeviceMessagingPort deviceMessagingPort,
            Clock clock) {
        this.registryPort = registryPort;
        this.sessionPort = sessionPort;
        this.deviceMessagingPort = deviceMessagingPort;
        this.clock = clock;
    }

    public LockerServiceStatusResponse execute(
            UUID lockerId, LockerServiceStatusRequest request, UUID actorUserId) {
        String targetStatus =
                request.getStatus() != null ? request.getStatus().trim().toUpperCase() : "";
        if (!"ACTIVE".equals(targetStatus) && !"OUT_OF_SERVICE".equals(targetStatus)) {
            throw new CoreException(
                    "ERR_VALIDATION",
                    "Status loker hanya boleh ACTIVE atau OUT_OF_SERVICE",
                    HttpStatus.BAD_REQUEST);
        }

        if ("OUT_OF_SERVICE".equals(targetStatus)) {
            SessionPort.SessionContextDto sessionCtx =
                    sessionPort.checkContext(null, null, lockerId);
            if (sessionCtx.getActiveSession() != null) {
                throw new CoreException(
                        "ERR_LOCKER_CURRENTLY_OCCUPIED",
                        "Loker masih memiliki sesi charging aktif. Selesaikan sesi atau lakukan manual unlock terlebih dahulu.",
                        HttpStatus.CONFLICT);
            }
        }

        RegistryPort.LockerServiceStatusUpdateResult updated =
                registryPort.updateLockerServiceStatus(
                        lockerId, targetStatus, request.getReason(), actorUserId);

        boolean mqttCommandSent = false;
        Optional<RegistryPort.LockerActiveDeviceDto> activeDevice =
                registryPort.resolveActiveDeviceByLocker(lockerId);
        if (activeDevice.isPresent()) {
            UUID deviceId = activeDevice.get().getDeviceId();
            CommandAction action =
                    "OUT_OF_SERVICE".equals(targetStatus)
                            ? CommandAction.SET_OUT_OF_SERVICE
                            : CommandAction.SET_ACTIVE;
            DisplayScreenType screen =
                    "OUT_OF_SERVICE".equals(targetStatus)
                            ? DisplayScreenType.OUT_OF_SERVICE
                            : DisplayScreenType.IDLE_AVAILABLE;
            String title =
                    "OUT_OF_SERVICE".equals(targetStatus) ? "Out of Service" : "Loker Tersedia";
            String msg =
                    "OUT_OF_SERVICE".equals(targetStatus)
                            ? (request.getReason() != null
                                    ? request.getReason()
                                    : "Loker sedang dalam pemeliharaan.")
                            : "Tap kartu untuk memulai pengisian.";
            try {
                deviceMessagingPort.publishCommand(
                        deviceId, action, Map.of("lockerId", lockerId.toString()));
                deviceMessagingPort.publishDisplay(deviceId, screen, title, msg, Map.of());
                mqttCommandSent = true;
            } catch (Exception ex) {
                log.warn(
                        "Registry updated locker status but MQTT publish failed: lockerId={}, status={}",
                        lockerId,
                        targetStatus);
            }
        }

        Instant updatedAt =
                updated.getUpdatedAt() != null ? updated.getUpdatedAt() : clock.instant();
        log.info(
                "AUDIT_LOCKER_SERVICE_STATUS actorUserId={} lockerId={} status={} mqttCommandSent={}",
                actorUserId,
                lockerId,
                updated.getStatus(),
                mqttCommandSent);

        return new LockerServiceStatusResponse(
                lockerId,
                updated.getStatus(),
                updated.getOutOfServiceReason(),
                mqttCommandSent,
                updatedAt);
    }
}
