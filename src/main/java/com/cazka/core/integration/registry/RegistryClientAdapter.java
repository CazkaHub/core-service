package com.cazka.core.integration.registry;

import com.cazka.core.common.error.CoreException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Slf4j
@Component
@RequiredArgsConstructor
public class RegistryClientAdapter implements RegistryPort {

    @Qualifier("registryRestClient")
    private final RestClient registryRestClient;

    @Override
    public Optional<DeviceContextDto> resolveDeviceContext(UUID deviceId) {
        try {
            return Optional.ofNullable(
                    registryRestClient
                            .get()
                            .uri("/internal/v1/devices/{deviceId}/context", deviceId)
                            .retrieve()
                            .body(DeviceContextDto.class));
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (Exception ex) {
            log.error(
                    "Failed resolving device context from Device Registry: deviceId={}, error={}",
                    deviceId,
                    ex.getMessage());
            throw new CoreException(
                    "ERR_REGISTRY_UNAVAILABLE",
                    "Gagal menghubungi Device Registry Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public Optional<LockerActiveDeviceDto> resolveActiveDeviceByLocker(UUID lockerId) {
        try {
            return Optional.ofNullable(
                    registryRestClient
                            .get()
                            .uri("/internal/v1/lockers/{lockerId}/active-device", lockerId)
                            .retrieve()
                            .body(LockerActiveDeviceDto.class));
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (Exception ex) {
            log.error(
                    "Failed resolving active device by locker from Device Registry: lockerId={}, error={}",
                    lockerId,
                    ex.getMessage());
            throw new CoreException(
                    "ERR_REGISTRY_UNAVAILABLE",
                    "Gagal menghubungi Device Registry Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public LockerServiceStatusUpdateResult updateLockerServiceStatus(
            UUID lockerId, String status, String reason, UUID actorUserId) {
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("status", status);
            body.put("reason", reason);
            body.put("actorUserId", actorUserId);

            LockerServiceStatusUpdateResult res =
                    registryRestClient
                            .patch()
                            .uri("/internal/v1/lockers/{lockerId}/service-status", lockerId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(body)
                            .retrieve()
                            .body(LockerServiceStatusUpdateResult.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_REGISTRY_UNAVAILABLE",
                        "Respons kosong dari Device Registry Service",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new CoreException(
                    "ERR_LOCKER_NOT_FOUND", "Loker tidak ditemukan", HttpStatus.NOT_FOUND);
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error(
                    "Failed updating locker service status in Device Registry: lockerId={}, status={}, error={}",
                    lockerId,
                    status,
                    ex.getMessage());
            throw new CoreException(
                    "ERR_REGISTRY_UNAVAILABLE",
                    "Gagal memperbarui status loker di Device Registry Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
