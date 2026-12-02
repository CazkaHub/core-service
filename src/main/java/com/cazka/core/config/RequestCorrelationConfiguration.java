package com.cazka.core.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class RequestCorrelationConfiguration {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String REQUEST_ID_MDC_KEY = "requestId";
    private static final String HEADER_FORWARDED_FOR = "X-Forwarded-For";
    private static final int MAX_REQUEST_ID_LENGTH = 128;

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> requestCorrelationFilter() {
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new RequestLoggingFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    static class RequestLoggingFilter extends OncePerRequestFilter {

        private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

        @Override
        protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
            String path = request.getRequestURI();
            return path != null && (path.startsWith("/actuator") || path.equals("/error"));
        }

        @Override
        protected void doFilterInternal(
                @NonNull HttpServletRequest request,
                @NonNull HttpServletResponse response,
                @NonNull FilterChain filterChain)
                throws ServletException, IOException {
            long startNanos = System.nanoTime();
            String requestId = sanitizeOrGenerate(request.getHeader(REQUEST_ID_HEADER));
            String clientIp = resolveClientIp(request);
            String method = request.getMethod();
            String path = request.getRequestURI();

            MDC.put(REQUEST_ID_MDC_KEY, requestId);
            MDC.put("clientIp", clientIp);
            MDC.put("httpMethod", method);
            MDC.put("httpPath", path);
            response.setHeader(REQUEST_ID_HEADER, requestId);

            Throwable failure = null;
            try {
                filterChain.doFilter(request, response);
            } catch (Throwable ex) {
                failure = ex;
                throw ex;
            } finally {
                long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
                int status =
                        failure != null
                                ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR
                                : response.getStatus();
                String outcome = classifyOutcome(status, failure);

                MDC.put("httpStatus", String.valueOf(status));
                MDC.put("durationMs", String.valueOf(durationMs));
                MDC.put("outcome", outcome);

                logAccess(method, path, clientIp, status, outcome, durationMs, failure);

                MDC.remove(REQUEST_ID_MDC_KEY);
                MDC.remove("clientIp");
                MDC.remove("httpMethod");
                MDC.remove("httpPath");
                MDC.remove("httpStatus");
                MDC.remove("durationMs");
                MDC.remove("outcome");
            }
        }

        private static void logAccess(
                String method,
                String path,
                String clientIp,
                int status,
                String outcome,
                long durationMs,
                Throwable failure) {
            if (failure != null || status >= 500) {
                log.error(
                        "HTTP request completed method={} path={} clientIp={} status={} outcome={} durationMs={}",
                        method,
                        path,
                        clientIp,
                        status,
                        outcome,
                        durationMs,
                        failure);
            } else if (status >= 400) {
                log.warn(
                        "HTTP request completed method={} path={} clientIp={} status={} outcome={} durationMs={}",
                        method,
                        path,
                        clientIp,
                        status,
                        outcome,
                        durationMs);
            } else {
                log.info(
                        "HTTP request completed method={} path={} clientIp={} status={} outcome={} durationMs={}",
                        method,
                        path,
                        clientIp,
                        status,
                        outcome,
                        durationMs);
            }
        }

        private static String sanitizeOrGenerate(String raw) {
            if (!StringUtils.hasText(raw)) {
                return UUID.randomUUID().toString();
            }
            String trimmed = raw.trim();
            if (trimmed.length() > MAX_REQUEST_ID_LENGTH
                    || !trimmed.matches("^[a-zA-Z0-9._:-]+$")) {
                return UUID.randomUUID().toString();
            }
            return trimmed;
        }

        private static String resolveClientIp(HttpServletRequest request) {
            String forwarded = request.getHeader(HEADER_FORWARDED_FOR);
            if (StringUtils.hasText(forwarded)) {
                int comma = forwarded.indexOf(',');
                return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
            }
            return request.getRemoteAddr();
        }

        private static String classifyOutcome(int status, Throwable failure) {
            if (failure != null || status >= 500) {
                return "server_error";
            }
            if (status >= 400) {
                return "client_error";
            }
            return "success";
        }
    }
}
