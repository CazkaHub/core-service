package com.cazka.core.integration.card;

import com.cazka.core.common.error.CoreException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class CardClientAdapter implements CardPort {

    @Qualifier("cardRestClient")
    private final RestClient cardRestClient;

    private final ObjectMapper objectMapper;

    @Override
    public VerifyCardResultDto verifyForTapIn(String cardUidHash, long minBalanceRequired) {
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("cardUidHash", cardUidHash);
            body.put("minBalanceRequired", minBalanceRequired);

            VerifyCardResultDto res =
                    cardRestClient
                            .post()
                            .uri("/internal/v1/cards/verify-for-tapin")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(body)
                            .retrieve()
                            .body(VerifyCardResultDto.class);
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
            log.error("Failed verifying card in Card Service: error={}", ex.getMessage());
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
            ChargeCardResultDto res =
                    cardRestClient
                            .post()
                            .uri("/internal/v1/cards/charge")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(body)
                            .retrieve()
                            .body(ChargeCardResultDto.class);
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
                    log.error(
                            "Failed parsing Card Service charge error response: sessionId={}, status={}",
                            sessionId,
                            ex.getStatusCode().value());
                    throw new CoreException(
                            "ERR_CARD_CHARGE_FAILED",
                            "Gagal memproses respons debit dari Card Service",
                            HttpStatus.BAD_GATEWAY);
                }
            }
            log.error(
                    "Card Service charge rejected with HTTP {}: sessionId={}",
                    ex.getStatusCode().value(),
                    sessionId);
            throw new CoreException(
                    "ERR_CARD_CHARGE_FAILED",
                    "Gagal melakukan debit kartu di Card Service",
                    HttpStatus.BAD_GATEWAY);
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error(
                    "Failed calling Card Service charge: sessionId={}, amountRp={}, error={}",
                    sessionId,
                    amount,
                    ex.getMessage());
            throw new CoreException(
                    "ERR_CARD_CHARGE_FAILED",
                    "Gagal menghubungi Card Service saat debit",
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
