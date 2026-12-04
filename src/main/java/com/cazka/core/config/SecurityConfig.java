package com.cazka.core.config;

import com.cazka.core.common.response.ApiErrorResponse;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration() {
        FilterRegistrationBean<JwtAuthenticationFilter> registration =
                new FilterRegistrationBean<>(jwtAuthenticationFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) {
        return http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth ->
                        auth.requestMatchers("/actuator/health", "/actuator/health/**")
                                .permitAll()
                                .requestMatchers("/internal/v1/**")
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/api/v1/lockers/*/manual-unlock")
                                .hasAnyRole("OWNER", "OPERATOR")
                                .requestMatchers(
                                        HttpMethod.PATCH, "/api/v1/lockers/*/service-status")
                                .hasAnyRole("OWNER", "OPERATOR")
                                .anyRequest()
                                .authenticated())
                .exceptionHandling(ex ->
                        ex.accessDeniedHandler(
                                        (_, res, _) -> {
                                            res.setStatus(HttpStatus.FORBIDDEN.value());
                                            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                                            ApiErrorResponse err =
                                                    ApiErrorResponse.of(
                                                            "ERR_FORBIDDEN_ROLE",
                                                            "Role tidak memiliki akses ke resource ini",
                                                            null,
                                                            clock.instant());
                                            res.getWriter()
                                                    .write(objectMapper.writeValueAsString(err));
                                        })
                                .authenticationEntryPoint((_, res, _) -> {
                                    res.setStatus(HttpStatus.UNAUTHORIZED.value());
                                    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
                                    ApiErrorResponse err =
                                            ApiErrorResponse.of(
                                                    "ERR_UNAUTHORIZED",
                                                    "Autentikasi diperlukan",
                                                    null,
                                                    clock.instant());
                                    res.getWriter().write(objectMapper.writeValueAsString(err));
                                }))
                .addFilterBefore(
                        jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
