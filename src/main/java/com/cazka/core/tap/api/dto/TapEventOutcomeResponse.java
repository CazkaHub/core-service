package com.cazka.core.tap.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class TapEventOutcomeResponse {

    private final boolean accepted;
    private final boolean duplicate;
    private final String tapType;
    private final String resultCode;
    private final String message;
    private final UUID sessionId;
    private final String commandId;
    private final Long totalCostRp;
    private final Long remainingBalanceRp;
    private final BigDecimal totalEnergyWh;

    public TapEventOutcomeResponse(
            boolean accepted,
            boolean duplicate,
            String tapType,
            String resultCode,
            String message,
            UUID sessionId,
            String commandId,
            Long totalCostRp,
            Long remainingBalanceRp,
            BigDecimal totalEnergyWh) {
        this.accepted = accepted;
        this.duplicate = duplicate;
        this.tapType = tapType;
        this.resultCode = resultCode;
        this.message = message;
        this.sessionId = sessionId;
        this.commandId = commandId;
        this.totalCostRp = totalCostRp;
        this.remainingBalanceRp = remainingBalanceRp;
        this.totalEnergyWh = totalEnergyWh;
    }

    public TapEventOutcomeResponse asDuplicate() {
        return new TapEventOutcomeResponse(
                accepted,
                true,
                tapType,
                resultCode,
                message,
                sessionId,
                commandId,
                totalCostRp,
                remainingBalanceRp,
                totalEnergyWh);
    }

    public boolean isAccepted() {
        return accepted;
    }

    public boolean isDuplicate() {
        return duplicate;
    }

    public String getTapType() {
        return tapType;
    }

    public String getResultCode() {
        return resultCode;
    }

    public String getMessage() {
        return message;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public String getCommandId() {
        return commandId;
    }

    public Long getTotalCostRp() {
        return totalCostRp;
    }

    public Long getRemainingBalanceRp() {
        return remainingBalanceRp;
    }

    public BigDecimal getTotalEnergyWh() {
        return totalEnergyWh;
    }
}
