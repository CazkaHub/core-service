package com.cazka.core.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class RequestCorrelationConfiguration {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> requestCorrelationFilter() {
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(
                new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(
                            @NonNull HttpServletRequest request,
                            @NonNull HttpServletResponse response,
                            @NonNull FilterChain filterChain)
                            throws ServletException, IOException {
                        String requestId = request.getHeader(REQUEST_ID_HEADER);
                        if (requestId == null || requestId.isBlank()) {
                            requestId = UUID.randomUUID().toString();
                        }
                        MDC.put("requestId", requestId);
                        response.setHeader(REQUEST_ID_HEADER, requestId);
                        try {
                            filterChain.doFilter(request, response);
                        } finally {
                            MDC.remove("requestId");
                        }
                    }
                });
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
