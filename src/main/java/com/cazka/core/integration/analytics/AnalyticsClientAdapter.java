package com.cazka.core.integration.analytics;

import com.cazka.core.config.CoreProperties;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class AnalyticsClientAdapter implements AnalyticsPort {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsClientAdapter.class);

    private final RestClient restClient;
    private final boolean enabled;

    public AnalyticsClientAdapter(CoreProperties properties) {
        this.enabled = properties.getCore().isAnalyticsIngestEnabled();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(
                Duration.ofMillis(properties.getCore().getHttpConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(properties.getCore().getHttpReadTimeoutMs()));
        this.restClient =
                RestClient.builder()
                        .baseUrl(properties.getCore().getAnalyticsServiceBaseUrl())
                        .requestFactory(factory)
                        .build();
    }

    @Override
    public void ingestCompletedSession(CompletedSessionFact fact) {
        if (!enabled) {
            return;
        }
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/analytics/ingest-completed-session")
                            .contentType(MediaType.APPLICATION_JSON);
            String requestId = MDC.get("requestId");
            if (requestId != null && !requestId.isBlank()) {
                req = req.header("X-Request-Id", requestId);
            }
            req.body(fact).retrieve().toBodilessEntity();
            log.info("Completed session forwarded to analytics: sessionId={}", fact.getSessionId());
        } catch (Exception ex) {
            log.warn(
                    "Non-fatal analytics ingest failure (session already completed): sessionId={}",
                    fact.getSessionId());
        }
    }
}
