package com.cazka.core.integration.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

public interface BillingPort {

    ActiveTariffDto getActiveTariff();

    BillCalculationDto calculateBill(CalculateBillCommand command);

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class ActiveTariffDto {

        private UUID id;
        private String name;
        private long baseFeeRp;
        private long energyRateRpPerWh;
        private long rentalRateRpPerMinute;
        private long minBalanceRequiredRp;
        private long plnCostRpPerKwh;
        private Instant effectiveFrom;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class CalculateBillCommand {

        private UUID sessionId;
        private UUID tariffId;
        private String sessionStatus;
        private Instant rentalStartedAt;
        private Instant endTime;
        private BigDecimal initialMeterWh;
        private BigDecimal finalMeterWh;

        @Builder.Default private boolean meterValid = true;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    class BillCalculationDto {

        private UUID sessionId;
        private UUID tariffId;
        private int rentalDurationSeconds;
        private int rentalMinutes;
        private BigDecimal totalEnergyWh;
        private long baseCostRp;
        private long rentalCostRp;
        private long energyCostRp;
        private long totalCostRp;
        private long estimatedPlnCostRp;
    }
}
