package com.cazka.core.config;

import com.cazka.core.common.response.ApiErrorResponse;
import java.time.Clock;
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
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, RsaJwtVerifier jwtVerifier, ObjectMapper objectMapper, Clock clock) {
        JwtAuthenticationFilter jwtFilter =
                new JwtAuthenticationFilter(jwtVerifier, objectMapper, clock);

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
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
