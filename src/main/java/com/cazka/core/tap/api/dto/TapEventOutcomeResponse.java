package com.cazka.core.tap.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder(toBuilder = true)
@AllArgsConstructor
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

    public TapEventOutcomeResponse asDuplicate() {
        return toBuilder().duplicate(true).build();
    }
}
