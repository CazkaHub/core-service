package com.cazka.core.config;

import com.cazka.core.common.logging.SensitiveDataMasker;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Slf4j
@Configuration
public class HttpClientConfiguration {

    private static final Pattern SENSITIVE_QUERY_PARAM_PATTERN =
            Pattern.compile("((?:cardUidHash|idempotencyKey)=)([^&]+)");

    @Bean("registryRestClient")
    public RestClient registryRestClient(CoreProperties properties) {
        return buildRestClient(
                "device-registry-service",
                properties.getCore().getDeviceRegistryBaseUrl(),
                properties);
    }

    @Bean("sessionRestClient")
    public RestClient sessionRestClient(CoreProperties properties) {
        return buildRestClient(
                "session-service", properties.getCore().getSessionServiceBaseUrl(), properties);
    }

    @Bean("billingRestClient")
    public RestClient billingRestClient(CoreProperties properties) {
        return buildRestClient(
                "billing-service", properties.getCore().getBillingServiceBaseUrl(), properties);
    }

    @Bean("cardRestClient")
    public RestClient cardRestClient(CoreProperties properties) {
        return buildRestClient(
                "card-service", properties.getCore().getCardServiceBaseUrl(), properties);
    }

    @Bean("telemetryRestClient")
    public RestClient telemetryRestClient(CoreProperties properties) {
        return buildRestClient(
                "telemetry-service", properties.getCore().getTelemetryServiceBaseUrl(), properties);
    }

    @Bean("analyticsRestClient")
    public RestClient analyticsRestClient(CoreProperties properties) {
        return buildRestClient(
                "analytics-service", properties.getCore().getAnalyticsServiceBaseUrl(), properties);
    }

    private RestClient buildRestClient(
            String targetService, String baseUrl, CoreProperties properties) {
        HttpClient httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(
                                Duration.ofMillis(properties.getCore().getHttpConnectTimeoutMs()))
                        .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(
                Duration.ofMillis(properties.getCore().getHttpReadTimeoutMs()));

        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor(requestIdPropagationInterceptor())
                .requestInterceptor(outboundHttpLoggingInterceptor(targetService))
                .build();
    }

    private ClientHttpRequestInterceptor requestIdPropagationInterceptor() {
        return (request, body, execution) -> {
            String requestId = MDC.get(RequestCorrelationConfiguration.REQUEST_ID_MDC_KEY);
            if (StringUtils.hasText(requestId)) {
                request.getHeaders()
                        .set(RequestCorrelationConfiguration.REQUEST_ID_HEADER, requestId);
            }
            return execution.execute(request, body);
        };
    }

    private ClientHttpRequestInterceptor outboundHttpLoggingInterceptor(String targetService) {
        return (request, body, execution) -> {
            long startNanos = System.nanoTime();
            String method = request.getMethod().name();
            String safeUri = sanitizeUriForLog(request.getURI());
            log.info(
                    "Outbound API request -> targetService={}, method={}, uri={}, bodyBytes={}",
                    targetService,
                    method,
                    safeUri,
                    body != null ? body.length : 0);
            try {
                ClientHttpResponse response = execution.execute(request, body);
                long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
                int status = response.getStatusCode().value();
                if (status >= 500) {
                    log.error(
                            "Outbound API response <- targetService={}, method={}, uri={}, status={}, durationMs={}",
                            targetService,
                            method,
                            safeUri,
                            status,
                            durationMs);
                } else if (status >= 400) {
                    log.warn(
                            "Outbound API response <- targetService={}, method={}, uri={}, status={}, durationMs={}",
                            targetService,
                            method,
                            safeUri,
                            status,
                            durationMs);
                } else {
                    log.info(
                            "Outbound API response <- targetService={}, method={}, uri={}, status={}, durationMs={}",
                            targetService,
                            method,
                            safeUri,
                            status,
                            durationMs);
                }
                return response;
            } catch (IOException | RuntimeException ex) {
                long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
                log.error(
                        "Outbound API call failed <- targetService={}, method={}, uri={}, errorType={}, error={}, durationMs={}",
                        targetService,
                        method,
                        safeUri,
                        ex.getClass().getSimpleName(),
                        ex.getMessage(),
                        durationMs);
                throw ex;
            }
        };
    }

    static String sanitizeUriForLog(URI uri) {
        if (uri == null) {
            return "";
        }
        String raw = uri.toString();
        Matcher matcher = SENSITIVE_QUERY_PARAM_PATTERN.matcher(raw);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String masked = SensitiveDataMasker.mask(matcher.group(2));
            matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(1) + masked));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }
}
