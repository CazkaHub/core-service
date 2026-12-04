package com.cazka.core.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfiguration {

    @Bean("registryRestClient")
    public RestClient registryRestClient(CoreProperties properties) {
        return buildRestClient(properties.getCore().getDeviceRegistryBaseUrl(), properties);
    }

    @Bean("sessionRestClient")
    public RestClient sessionRestClient(CoreProperties properties) {
        return buildRestClient(properties.getCore().getSessionServiceBaseUrl(), properties);
    }

    @Bean("billingRestClient")
    public RestClient billingRestClient(CoreProperties properties) {
        return buildRestClient(properties.getCore().getBillingServiceBaseUrl(), properties);
    }

    @Bean("cardRestClient")
    public RestClient cardRestClient(CoreProperties properties) {
        return buildRestClient(properties.getCore().getCardServiceBaseUrl(), properties);
    }

    @Bean("telemetryRestClient")
    public RestClient telemetryRestClient(CoreProperties properties) {
        return buildRestClient(properties.getCore().getTelemetryServiceBaseUrl(), properties);
    }

    @Bean("analyticsRestClient")
    public RestClient analyticsRestClient(CoreProperties properties) {
        return buildRestClient(properties.getCore().getAnalyticsServiceBaseUrl(), properties);
    }

    private RestClient buildRestClient(String baseUrl, CoreProperties properties) {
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
}
