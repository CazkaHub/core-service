package com.cazka.core.integration.card;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

public interface CardPort {

    VerifyCardResultDto verifyForTapIn(String cardUidHash, long minBalanceRequired);

    ChargeCardResultDto charge(UUID cardId, UUID sessionId, long amount, String idempotencyKey);

    class VerifyCardResultDto {

        private boolean isValid;
        private UUID cardId;
        private Long currentBalance;
        private String rejectionCode;
        private String message;

        public VerifyCardResultDto() {}

        @JsonProperty("isValid")
        public boolean isValid() {
            return isValid;
        }

        @JsonProperty("isValid")
        public void setValid(boolean valid) {
            isValid = valid;
        }

        public UUID getCardId() {
            return cardId;
        }

        public void setCardId(UUID cardId) {
            this.cardId = cardId;
        }

        public Long getCurrentBalance() {
            return currentBalance;
        }

        public void setCurrentBalance(Long currentBalance) {
            this.currentBalance = currentBalance;
        }

        public String getRejectionCode() {
            return rejectionCode;
        }

        public void setRejectionCode(String rejectionCode) {
            this.rejectionCode = rejectionCode;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }
    }

    class ChargeCardResultDto {

        private boolean paymentSuccess;
        private Boolean isIdempotentReplay;
        private UUID transactionId;
        private long balanceBefore;
        private long balanceAfter;
        private Long requiredAmount;
        private Long shortfallAmount;
        private String failureCode;
        private String message;

        public ChargeCardResultDto() {}

        public boolean isPaymentSuccess() {
            return paymentSuccess;
        }

        public void setPaymentSuccess(boolean paymentSuccess) {
            this.paymentSuccess = paymentSuccess;
        }

        @JsonProperty("isIdempotentReplay")
        public Boolean getIdempotentReplay() {
            return isIdempotentReplay;
        }

        @JsonProperty("isIdempotentReplay")
        public void setIdempotentReplay(Boolean idempotentReplay) {
            isIdempotentReplay = idempotentReplay;
        }

        public UUID getTransactionId() {
            return transactionId;
        }

        public void setTransactionId(UUID transactionId) {
            this.transactionId = transactionId;
        }

        public long getBalanceBefore() {
            return balanceBefore;
        }

        public void setBalanceBefore(long balanceBefore) {
            this.balanceBefore = balanceBefore;
        }

        public long getBalanceAfter() {
            return balanceAfter;
        }

        public void setBalanceAfter(long balanceAfter) {
            this.balanceAfter = balanceAfter;
        }

        public Long getRequiredAmount() {
            return requiredAmount;
        }

        public void setRequiredAmount(Long requiredAmount) {
            this.requiredAmount = requiredAmount;
        }

        public Long getShortfallAmount() {
            return shortfallAmount;
        }

        public void setShortfallAmount(Long shortfallAmount) {
            this.shortfallAmount = shortfallAmount;
        }

        public String getFailureCode() {
            return failureCode;
        }

        public void setFailureCode(String failureCode) {
            this.failureCode = failureCode;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }
    }
}
