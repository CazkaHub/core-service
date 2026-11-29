package com.cazka.core.integration.card;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.CoreProperties;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@Component
public class CardClientAdapter implements CardPort {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public CardClientAdapter(CoreProperties properties, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(
                Duration.ofMillis(properties.getCore().getHttpConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(properties.getCore().getHttpReadTimeoutMs()));
        this.restClient =
                RestClient.builder()
                        .baseUrl(properties.getCore().getCardServiceBaseUrl())
                        .requestFactory(factory)
                        .build();
    }

    @Override
    public VerifyCardResultDto verifyForTapIn(String cardUidHash, long minBalanceRequired) {
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("cardUidHash", cardUidHash);
            body.put("minBalanceRequired", minBalanceRequired);
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/cards/verify-for-tapin")
                            .contentType(MediaType.APPLICATION_JSON);
            String requestId = MDC.get("requestId");
            if (requestId != null && !requestId.isBlank()) {
                req = req.header("X-Request-Id", requestId);
            }
            VerifyCardResultDto res = req.body(body).retrieve().body(VerifyCardResultDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_CARD_SERVICE_UNAVAILABLE",
                        "Respons kosong dari Card Service",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_CARD_SERVICE_UNAVAILABLE",
                    "Gagal memverifikasi kartu di Card Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public ChargeCardResultDto charge(
            UUID cardId, UUID sessionId, long amount, String idempotencyKey) {
        Map<String, Object> body = new HashMap<>();
        body.put("cardId", cardId);
        body.put("sessionId", sessionId);
        body.put("amount", amount);
        body.put("idempotencyKey", idempotencyKey);
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/cards/charge")
                            .contentType(MediaType.APPLICATION_JSON);
            String requestId = MDC.get("requestId");
            if (requestId != null && !requestId.isBlank()) {
                req = req.header("X-Request-Id", requestId);
            }
            ChargeCardResultDto res = req.body(body).retrieve().body(ChargeCardResultDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_CARD_CHARGE_FAILED",
                        "Respons kosong saat melakukan debit kartu",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode().value() == HttpStatus.CONFLICT.value()
                    || ex.getStatusCode().value() == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
                try {
                    return objectMapper.readValue(
                            ex.getResponseBodyAsString(), ChargeCardResultDto.class);
                } catch (Exception parseEx) {
                    throw new CoreException(
                            "ERR_CARD_CHARGE_FAILED",
                            "Gagal memproses respons debit dari Card Service",
                            HttpStatus.BAD_GATEWAY);
                }
            }
            throw new CoreException(
                    "ERR_CARD_CHARGE_FAILED",
                    "Gagal melakukan debit kartu di Card Service",
                    HttpStatus.BAD_GATEWAY);
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CoreException(
                    "ERR_CARD_CHARGE_FAILED",
                    "Gagal menghubungi Card Service saat debit",
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
