package com.cazka.core.integration.registry;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.CoreProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
public class RegistryClientAdapter implements RegistryPort {

    private final RestClient restClient;

    public RegistryClientAdapter(CoreProperties properties) {
        HttpClient httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(
                                Duration.ofMillis(properties.getCore().getHttpConnectTimeoutMs()))
                        .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(properties.getCore().getHttpReadTimeoutMs()));
        this.restClient =
                RestClient.builder()
                        .baseUrl(properties.getCore().getDeviceRegistryBaseUrl())
                        .requestFactory(factory)
                        .build();
    }

    @Override
    public Optional<DeviceContextDto> resolveDeviceContext(UUID deviceId) {
        try {
            RestClient.RequestHeadersSpec<?> req =
                    restClient.get().uri("/internal/v1/devices/{deviceId}/context", deviceId);
            req = withRequestId(req);
            return Optional.ofNullable(req.retrieve().body(DeviceContextDto.class));
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_REGISTRY_UNAVAILABLE",
                    "Gagal menghubungi Device Registry Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public Optional<LockerActiveDeviceDto> resolveActiveDeviceByLocker(UUID lockerId) {
        try {
            RestClient.RequestHeadersSpec<?> req =
                    restClient.get().uri("/internal/v1/lockers/{lockerId}/active-device", lockerId);
            req = withRequestId(req);
            return Optional.ofNullable(req.retrieve().body(LockerActiveDeviceDto.class));
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (Exception ex) {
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
            RestClient.RequestBodySpec req =
                    restClient
                            .patch()
                            .uri("/internal/v1/lockers/{lockerId}/service-status", lockerId)
                            .contentType(MediaType.APPLICATION_JSON);
            String requestId = MDC.get("requestId");
            if (requestId != null && !requestId.isBlank()) {
                req = req.header("X-Request-Id", requestId);
            }
            LockerServiceStatusUpdateResult res =
                    req.body(body).retrieve().body(LockerServiceStatusUpdateResult.class);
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
            throw new CoreException(
                    "ERR_REGISTRY_UNAVAILABLE",
                    "Gagal memperbarui status loker di Device Registry Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    private RestClient.RequestHeadersSpec<?> withRequestId(RestClient.RequestHeadersSpec<?> req) {
        String requestId = MDC.get("requestId");
        if (requestId != null && !requestId.isBlank()) {
            return req.header("X-Request-Id", requestId);
        }
        return req;
    }
}
