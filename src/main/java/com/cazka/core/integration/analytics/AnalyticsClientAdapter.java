package com.cazka.core.integration.analytics;

import com.cazka.core.config.CoreProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Slf4j
@Component
@RequiredArgsConstructor
public class AnalyticsClientAdapter implements AnalyticsPort {

    @Qualifier("analyticsRestClient")
    private final RestClient analyticsRestClient;

    private final CoreProperties properties;

    @Override
    public void ingestCompletedSession(CompletedSessionFact fact) {
        if (!properties.getCore().isAnalyticsIngestEnabled()) {
            return;
        }
        try {
            analyticsRestClient
                    .post()
                    .uri("/internal/v1/analytics/ingest-completed-session")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fact)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Completed session forwarded to analytics: sessionId={}", fact.getSessionId());
        } catch (Exception ex) {
            log.warn(
                    "Non-fatal analytics ingest failure (session already completed): sessionId={}, error={}",
                    fact.getSessionId(),
                    ex.getMessage());
        }
    }
}
