package com.cazka.core.integration.session;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.CoreProperties;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class SessionClientAdapter implements SessionPort {

    private static final Logger log = LoggerFactory.getLogger(SessionClientAdapter.class);

    private final RestClient restClient;

    public SessionClientAdapter(CoreProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(
                Duration.ofMillis(properties.getCore().getHttpConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(properties.getCore().getHttpReadTimeoutMs()));
        this.restClient =
                RestClient.builder()
                        .baseUrl(properties.getCore().getSessionServiceBaseUrl())
                        .requestFactory(factory)
                        .build();
    }

    @Override
    public SessionContextDto checkContext(String cardUidHash, UUID cardId, UUID lockerId) {
        try {
            RestClient.RequestHeadersSpec<?> req =
                    restClient
                            .get()
                            .uri(uriBuilder -> {
                                var b =
                                        uriBuilder
                                                .path("/internal/v1/sessions/check-context")
                                                .queryParam("lockerId", lockerId);
                                if (cardUidHash != null && !cardUidHash.isBlank()) {
                                    b = b.queryParam("cardUidHash", cardUidHash);
                                }
                                if (cardId != null) {
                                    b = b.queryParam("cardId", cardId);
                                }
                                return b.build();
                            });
            req = withRequestId(req);
            SessionContextDto res = req.retrieve().body(SessionContextDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_SESSION_UNAVAILABLE",
                        "Respons kosong dari Session Service",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_SESSION_UNAVAILABLE",
                    "Gagal menghubungi Session Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public StartSessionResultDto startSession(StartSessionCommand command) {
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/sessions/start")
                            .contentType(MediaType.APPLICATION_JSON);
            req = withRequestId(req);
            StartSessionResultDto res =
                    req.body(command).retrieve().body(StartSessionResultDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_SESSION_UNAVAILABLE",
                        "Respons kosong saat membuat sesi",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_SESSION_START_FAILED",
                    "Gagal membuat sesi charging di Session Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public CompleteSessionResultDto completeSession(
            UUID sessionId, CompleteSessionCommand command) {
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/sessions/{sessionId}/complete", sessionId)
                            .contentType(MediaType.APPLICATION_JSON);
            req = withRequestId(req);
            CompleteSessionResultDto res =
                    req.body(command).retrieve().body(CompleteSessionResultDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_SESSION_COMPLETE_FAILED",
                        "Respons kosong saat menyelesaikan sesi",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_SESSION_COMPLETE_FAILED",
                    "Gagal menyelesaikan sesi di Session Service (perlu rekonsiliasi)",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public CompleteSessionResultDto forceCloseSession(UUID sessionId) {
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/sessions/{sessionId}/force-close", sessionId);
            req = withRequestId(req);
            CompleteSessionResultDto res = req.retrieve().body(CompleteSessionResultDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_SESSION_FORCE_CLOSE_FAILED",
                        "Respons kosong saat force-close sesi",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_SESSION_FORCE_CLOSE_FAILED",
                    "Gagal melakukan force-close sesi di Session Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public void recordHardwareEvent(HardwareEventCommand command) {
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/locker-states/hardware-event")
                            .contentType(MediaType.APPLICATION_JSON);
            req = withRequestId(req);
            req.body(command).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_SESSION_UNAVAILABLE",
                    "Gagal meneruskan hardware state ke Session Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public void recordTapEvent(TapEventRecordCommand command) {
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/tap-events")
                            .contentType(MediaType.APPLICATION_JSON);
            req = withRequestId(req);
            req.body(command).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.warn(
                    "Non-fatal failure recording tap event: lockerId={}, result={}",
                    command.getLockerId(),
                    command.getResult());
        }
    }

    private RestClient.RequestHeadersSpec<?> withRequestId(RestClient.RequestHeadersSpec<?> req) {
        String requestId = MDC.get("requestId");
        if (requestId != null && !requestId.isBlank()) {
            return req.header("X-Request-Id", requestId);
        }
        return req;
    }

    private RestClient.RequestBodySpec withRequestId(RestClient.RequestBodySpec req) {
        String requestId = MDC.get("requestId");
        if (requestId != null && !requestId.isBlank()) {
            return req.header("X-Request-Id", requestId);
        }
        return req;
    }
}
