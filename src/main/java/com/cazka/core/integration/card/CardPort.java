package com.cazka.core.integration.card;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

public interface CardPort {

    VerifyCardResultDto verifyForTapIn(String cardUidHash, long minBalanceRequired);

    ChargeCardResultDto charge(UUID cardId, UUID sessionId, long amount, String idempotencyKey);

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class VerifyCardResultDto {

        @JsonProperty("isValid")
        private boolean valid;

        private UUID cardId;
        private Long currentBalance;
        private String rejectionCode;
        private String message;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class ChargeCardResultDto {

        private boolean paymentSuccess;

        @JsonProperty("isIdempotentReplay")
        private Boolean idempotentReplay;

        private UUID transactionId;
        private long balanceBefore;
        private long balanceAfter;
        private Long requiredAmount;
        private Long shortfallAmount;
        private String failureCode;
        private String message;
    }
}
