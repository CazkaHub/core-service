package com.cazka.core.integration.session;

import com.cazka.core.common.error.CoreException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Slf4j
@Component
@RequiredArgsConstructor
public class SessionClientAdapter implements SessionPort {

    @Qualifier("sessionRestClient")
    private final RestClient sessionRestClient;

    @Override
    public SessionContextDto checkContext(String cardUidHash, UUID cardId, UUID lockerId) {
        try {
            SessionContextDto res =
                    sessionRestClient
                            .get()
                            .uri(uriBuilder -> {
                                var builder =
                                        uriBuilder
                                                .path("/internal/v1/sessions/check-context")
                                                .queryParam("lockerId", lockerId);
                                if (cardUidHash != null && !cardUidHash.isBlank()) {
                                    builder = builder.queryParam("cardUidHash", cardUidHash);
                                }
                                if (cardId != null) {
                                    builder = builder.queryParam("cardId", cardId);
                                }
                                return builder.build();
                            })
                            .retrieve()
                            .body(SessionContextDto.class);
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
            log.error(
                    "Failed checking session context in Session Service: lockerId={}, error={}",
                    lockerId,
                    ex.getMessage());
            throw new CoreException(
                    "ERR_SESSION_UNAVAILABLE",
                    "Gagal menghubungi Session Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public StartSessionResultDto startSession(StartSessionCommand command) {
        try {
            StartSessionResultDto res =
                    sessionRestClient
                            .post()
                            .uri("/internal/v1/sessions/start")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(command)
                            .retrieve()
                            .body(StartSessionResultDto.class);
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
            log.error(
                    "Failed starting session in Session Service: lockerId={}, deviceId={}, error={}",
                    command.getLockerId(),
                    command.getDeviceId(),
                    ex.getMessage());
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
            CompleteSessionResultDto res =
                    sessionRestClient
                            .post()
                            .uri("/internal/v1/sessions/{sessionId}/complete", sessionId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(command)
                            .retrieve()
                            .body(CompleteSessionResultDto.class);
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
            log.error(
                    "Failed completing session in Session Service (reconciliation required): sessionId={}, error={}",
                    sessionId,
                    ex.getMessage());
            throw new CoreException(
                    "ERR_SESSION_COMPLETE_FAILED",
                    "Gagal menyelesaikan sesi di Session Service (perlu rekonsiliasi)",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public CompleteSessionResultDto forceCloseSession(UUID sessionId) {
        try {
            CompleteSessionResultDto res =
                    sessionRestClient
                            .post()
                            .uri("/internal/v1/sessions/{sessionId}/force-close", sessionId)
                            .retrieve()
                            .body(CompleteSessionResultDto.class);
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
            log.error(
                    "Failed force-closing session in Session Service: sessionId={}, error={}",
                    sessionId,
                    ex.getMessage());
            throw new CoreException(
                    "ERR_SESSION_FORCE_CLOSE_FAILED",
                    "Gagal melakukan force-close sesi di Session Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public void recordHardwareEvent(HardwareEventCommand command) {
        try {
            sessionRestClient
                    .post()
                    .uri("/internal/v1/locker-states/hardware-event")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(command)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.error(
                    "Failed forwarding hardware state to Session Service: deviceId={}, lockerId={}, error={}",
                    command.getDeviceId(),
                    command.getLockerId(),
                    ex.getMessage());
            throw new CoreException(
                    "ERR_SESSION_UNAVAILABLE",
                    "Gagal meneruskan hardware state ke Session Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public void recordTapEvent(TapEventRecordCommand command) {
        try {
            sessionRestClient
                    .post()
                    .uri("/internal/v1/tap-events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(command)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn(
                    "Non-fatal failure recording tap event: lockerId={}, result={}, error={}",
                    command.getLockerId(),
                    command.getResult(),
                    ex.getMessage());
        }
    }
}
