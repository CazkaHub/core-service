package com.cazka.core.integration.telemetry;

import com.cazka.core.common.error.CoreException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Slf4j
@Component
@RequiredArgsConstructor
public class TelemetryClientAdapter implements TelemetryPort {

    @Qualifier("telemetryRestClient")
    private final RestClient telemetryRestClient;

    @Override
    public void ingest(TelemetryIngestCommand command) {
        try {
            telemetryRestClient
                    .post()
                    .uri("/internal/v1/telemetry/ingest")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(command)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.error(
                    "Failed forwarding telemetry to Telemetry Service: deviceId={}, error={}",
                    command.getDeviceId(),
                    ex.getMessage());
            throw new CoreException(
                    "ERR_TELEMETRY_UNAVAILABLE",
                    "Gagal meneruskan telemetri ke Telemetry Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
