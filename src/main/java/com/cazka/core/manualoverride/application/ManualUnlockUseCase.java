package com.cazka.core.manualoverride.application;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.integration.device.DeviceMessagingPort;
import com.cazka.core.integration.registry.RegistryPort;
import com.cazka.core.integration.session.SessionPort;
import com.cazka.core.manualoverride.api.dto.ManualUnlockRequest;
import com.cazka.core.manualoverride.api.dto.ManualUnlockResponse;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class ManualUnlockUseCase {

    private static final Logger log = LoggerFactory.getLogger(ManualUnlockUseCase.class);

    private final RegistryPort registryPort;
    private final SessionPort sessionPort;
    private final DeviceMessagingPort deviceMessagingPort;
    private final Clock clock;

    public ManualUnlockUseCase(
            RegistryPort registryPort,
            SessionPort sessionPort,
            DeviceMessagingPort deviceMessagingPort,
            Clock clock) {
        this.registryPort = registryPort;
        this.sessionPort = sessionPort;
        this.deviceMessagingPort = deviceMessagingPort;
        this.clock = clock;
    }

    public ManualUnlockResponse execute(
            UUID lockerId, ManualUnlockRequest request, UUID actorUserId) {
        String reason =
                request != null && request.getReason() != null ? request.getReason().trim() : "";
        if (reason.length() < 10) {
            throw new CoreException(
                    "ERR_REASON_REQUIRED",
                    "Alasan manual unlock wajib diisi minimal 10 karakter",
                    HttpStatus.BAD_REQUEST);
        }

        RegistryPort.LockerActiveDeviceDto activeDevice =
                registryPort
                        .resolveActiveDeviceByLocker(lockerId)
                        .orElseThrow(() ->
                                new CoreException(
                                        "ERR_NO_ACTIVE_DEVICE",
                                        "Locker tidak memiliki perangkat ESP32 berstatus ACTIVE",
                                        HttpStatus.UNPROCESSABLE_ENTITY));

        UUID forceClosedSessionId = null;
        SessionPort.SessionContextDto sessionCtx = sessionPort.checkContext(null, null, lockerId);
        if (sessionCtx.getActiveSession() != null && request.isForceCompleteActiveSession()) {
            UUID activeSessionId = sessionCtx.getActiveSession().getSessionId();
            sessionPort.forceCloseSession(activeSessionId);
            forceClosedSessionId = activeSessionId;
        }

        String commandId;
        try {
            commandId =
                    deviceMessagingPort.publishCommand(
                            activeDevice.getDeviceId(),
                            CommandAction.ADMIN_UNLOCK,
                            Map.of(
                                    "lockerId", lockerId.toString(),
                                    "actorUserId", actorUserId.toString()));
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_MQTT_PUBLISH_FAILED",
                    "Gagal mengirim perintah buka kunci manual ke perangkat",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }

        try {
            deviceMessagingPort.publishDisplay(
                    activeDevice.getDeviceId(),
                    DisplayScreenType.IDLE_AVAILABLE,
                    "Loker Dibuka Petugas",
                    "Silakan ambil perangkat Anda.",
                    Map.of("commandId", commandId));
        } catch (Exception ex) {
            log.warn(
                    "Non-fatal display publish failure after ADMIN_UNLOCK: deviceId={}, commandId={}",
                    activeDevice.getDeviceId(),
                    commandId);
        }

        Instant sentAt = clock.instant();
        log.info(
                "AUDIT_MANUAL_UNLOCK actorUserId={} lockerId={} deviceId={} commandId={} forceClosedSessionId={} reason={}",
                actorUserId,
                lockerId,
                activeDevice.getDeviceId(),
                commandId,
                forceClosedSessionId,
                reason);

        return new ManualUnlockResponse(
                commandId,
                lockerId,
                activeDevice.getDeviceId(),
                CommandAction.ADMIN_UNLOCK.name(),
                forceClosedSessionId,
                sentAt);
    }
}
