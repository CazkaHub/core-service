package com.cazka.core.integration.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface BillingPort {

    ActiveTariffDto getActiveTariff();

    BillCalculationDto calculateBill(CalculateBillCommand command);

    class ActiveTariffDto {

        private UUID id;
        private String name;
        private long baseFeeRp;
        private long energyRateRpPerWh;
        private long rentalRateRpPerMinute;
        private long minBalanceRequiredRp;
        private long plnCostRpPerKwh;
        private Instant effectiveFrom;

        public ActiveTariffDto() {}

        public UUID getId() {
            return id;
        }

        public void setId(UUID id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public long getBaseFeeRp() {
            return baseFeeRp;
        }

        public void setBaseFeeRp(long baseFeeRp) {
            this.baseFeeRp = baseFeeRp;
        }

        public long getEnergyRateRpPerWh() {
            return energyRateRpPerWh;
        }

        public void setEnergyRateRpPerWh(long energyRateRpPerWh) {
            this.energyRateRpPerWh = energyRateRpPerWh;
        }

        public long getRentalRateRpPerMinute() {
            return rentalRateRpPerMinute;
        }

        public void setRentalRateRpPerMinute(long rentalRateRpPerMinute) {
            this.rentalRateRpPerMinute = rentalRateRpPerMinute;
        }

        public long getMinBalanceRequiredRp() {
            return minBalanceRequiredRp;
        }

        public void setMinBalanceRequiredRp(long minBalanceRequiredRp) {
            this.minBalanceRequiredRp = minBalanceRequiredRp;
        }

        public long getPlnCostRpPerKwh() {
            return plnCostRpPerKwh;
        }

        public void setPlnCostRpPerKwh(long plnCostRpPerKwh) {
            this.plnCostRpPerKwh = plnCostRpPerKwh;
        }

        public Instant getEffectiveFrom() {
            return effectiveFrom;
        }

        public void setEffectiveFrom(Instant effectiveFrom) {
            this.effectiveFrom = effectiveFrom;
        }
    }

    class CalculateBillCommand {

        private UUID sessionId;
        private UUID tariffId;
        private String sessionStatus;
        private Instant rentalStartedAt;
        private Instant endTime;
        private BigDecimal initialMeterWh;
        private BigDecimal finalMeterWh;
        private boolean meterValid = true;

        public CalculateBillCommand() {}

        public UUID getSessionId() {
            return sessionId;
        }

        public void setSessionId(UUID sessionId) {
            this.sessionId = sessionId;
        }

        public UUID getTariffId() {
            return tariffId;
        }

        public void setTariffId(UUID tariffId) {
            this.tariffId = tariffId;
        }

        public String getSessionStatus() {
            return sessionStatus;
        }

        public void setSessionStatus(String sessionStatus) {
            this.sessionStatus = sessionStatus;
        }

        public Instant getRentalStartedAt() {
            return rentalStartedAt;
        }

        public void setRentalStartedAt(Instant rentalStartedAt) {
            this.rentalStartedAt = rentalStartedAt;
        }

        public Instant getEndTime() {
            return endTime;
        }

        public void setEndTime(Instant endTime) {
            this.endTime = endTime;
        }

        public BigDecimal getInitialMeterWh() {
            return initialMeterWh;
        }

        public void setInitialMeterWh(BigDecimal initialMeterWh) {
            this.initialMeterWh = initialMeterWh;
        }

        public BigDecimal getFinalMeterWh() {
            return finalMeterWh;
        }

        public void setFinalMeterWh(BigDecimal finalMeterWh) {
            this.finalMeterWh = finalMeterWh;
        }

        public boolean isMeterValid() {
            return meterValid;
        }

        public void setMeterValid(boolean meterValid) {
            this.meterValid = meterValid;
        }
    }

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

        public BillCalculationDto() {}

        public UUID getSessionId() {
            return sessionId;
        }

        public void setSessionId(UUID sessionId) {
            this.sessionId = sessionId;
        }

        public UUID getTariffId() {
            return tariffId;
        }

        public void setTariffId(UUID tariffId) {
            this.tariffId = tariffId;
        }

        public int getRentalDurationSeconds() {
            return rentalDurationSeconds;
        }

        public void setRentalDurationSeconds(int rentalDurationSeconds) {
            this.rentalDurationSeconds = rentalDurationSeconds;
        }

        public int getRentalMinutes() {
            return rentalMinutes;
        }

        public void setRentalMinutes(int rentalMinutes) {
            this.rentalMinutes = rentalMinutes;
        }

        public BigDecimal getTotalEnergyWh() {
            return totalEnergyWh;
        }

        public void setTotalEnergyWh(BigDecimal totalEnergyWh) {
            this.totalEnergyWh = totalEnergyWh;
        }

        public long getBaseCostRp() {
            return baseCostRp;
        }

        public void setBaseCostRp(long baseCostRp) {
            this.baseCostRp = baseCostRp;
        }

        public long getRentalCostRp() {
            return rentalCostRp;
        }

        public void setRentalCostRp(long rentalCostRp) {
            this.rentalCostRp = rentalCostRp;
        }

        public long getEnergyCostRp() {
            return energyCostRp;
        }

        public void setEnergyCostRp(long energyCostRp) {
            this.energyCostRp = energyCostRp;
        }

        public long getTotalCostRp() {
            return totalCostRp;
        }

        public void setTotalCostRp(long totalCostRp) {
            this.totalCostRp = totalCostRp;
        }

        public long getEstimatedPlnCostRp() {
            return estimatedPlnCostRp;
        }

        public void setEstimatedPlnCostRp(long estimatedPlnCostRp) {
            this.estimatedPlnCostRp = estimatedPlnCostRp;
        }
    }
}
