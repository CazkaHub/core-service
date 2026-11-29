package com.cazka.core.integration.telemetry;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.CoreProperties;
import java.time.Duration;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class TelemetryClientAdapter implements TelemetryPort {

    private final RestClient restClient;

    public TelemetryClientAdapter(CoreProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(
                Duration.ofMillis(properties.getCore().getHttpConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(properties.getCore().getHttpReadTimeoutMs()));
        this.restClient =
                RestClient.builder()
                        .baseUrl(properties.getCore().getTelemetryServiceBaseUrl())
                        .requestFactory(factory)
                        .build();
    }

    @Override
    public void ingest(TelemetryIngestCommand command) {
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/telemetry/ingest")
                            .contentType(MediaType.APPLICATION_JSON);
            String requestId = MDC.get("requestId");
            if (requestId != null && !requestId.isBlank()) {
                req = req.header("X-Request-Id", requestId);
            }
            req.body(command).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_TELEMETRY_UNAVAILABLE",
                    "Gagal meneruskan telemetri ke Telemetry Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
