package com.cazka.core.tap.application;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.common.logging.SensitiveDataMasker;
import com.cazka.core.integration.analytics.AnalyticsPort;
import com.cazka.core.integration.billing.BillingPort;
import com.cazka.core.integration.card.CardPort;
import com.cazka.core.integration.device.DeviceMessagingPort;
import com.cazka.core.integration.registry.RegistryPort;
import com.cazka.core.integration.session.SessionPort;
import com.cazka.core.integration.telemetry.TelemetryPort;
import com.cazka.core.tap.api.dto.HardwareStateEventRequest;
import com.cazka.core.tap.api.dto.TapEventOutcomeResponse;
import com.cazka.core.tap.api.dto.TapEventRequest;
import com.cazka.core.tap.api.dto.TelemetryEventRequest;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import com.cazka.core.tap.domain.TapType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TapOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(TapOrchestrationService.class);
    private static final int MAX_IDEMPOTENCY_CACHE_SIZE = 10_000;

    private final RegistryPort registryPort;
    private final SessionPort sessionPort;
    private final BillingPort billingPort;
    private final CardPort cardPort;
    private final TelemetryPort telemetryPort;
    private final AnalyticsPort analyticsPort;
    private final DeviceMessagingPort deviceMessagingPort;
    private final Clock clock;

    private final ConcurrentHashMap<String, TapEventOutcomeResponse> processedTaps =
            new ConcurrentHashMap<>();

    public TapOrchestrationService(
            RegistryPort registryPort,
            SessionPort sessionPort,
            BillingPort billingPort,
            CardPort cardPort,
            TelemetryPort telemetryPort,
            AnalyticsPort analyticsPort,
            DeviceMessagingPort deviceMessagingPort,
            Clock clock) {
        this.registryPort = registryPort;
        this.sessionPort = sessionPort;
        this.billingPort = billingPort;
        this.cardPort = cardPort;
        this.telemetryPort = telemetryPort;
        this.analyticsPort = analyticsPort;
        this.deviceMessagingPort = deviceMessagingPort;
        this.clock = clock;
    }

    public TapEventOutcomeResponse processTap(TapEventRequest request) {
        String idempotencyKey = request.getIdempotencyKey().trim();
        TapEventOutcomeResponse cached = processedTaps.get(idempotencyKey);
        if (cached != null) {
            log.info(
                    "Duplicate MQTT-01 tap ignored: deviceId={}, idempotencyKey={}",
                    request.getDeviceId(),
                    SensitiveDataMasker.mask(idempotencyKey));
            return cached.asDuplicate();
        }

        TapEventOutcomeResponse outcome = executeTapFlow(request, idempotencyKey);
        if (processedTaps.size() >= MAX_IDEMPOTENCY_CACHE_SIZE) {
            processedTaps.clear();
        }
        processedTaps.put(idempotencyKey, outcome);
        return outcome;
    }

    public void processHardwareState(HardwareStateEventRequest request) {
        RegistryPort.DeviceContextDto deviceCtx =
                registryPort
                        .resolveDeviceContext(request.getDeviceId())
                        .orElseThrow(() ->
                                new CoreException(
                                        "ERR_UNKNOWN_DEVICE",
                                        "Perangkat tidak terdaftar di Device Registry",
                                        HttpStatus.NOT_FOUND));

        if ("REVOKED".equalsIgnoreCase(deviceCtx.getDeviceStatus())) {
            throw new CoreException(
                    "ERR_DEVICE_REVOKED",
                    "Perangkat berstatus REVOKED tidak dapat mengirim hardware state",
                    HttpStatus.FORBIDDEN);
        }

        SessionPort.HardwareEventCommand cmd = new SessionPort.HardwareEventCommand();
        cmd.setDeviceId(deviceCtx.getDeviceId());
        cmd.setLockerId(deviceCtx.getLockerId());
        cmd.setStationId(deviceCtx.getStationId());
        cmd.setDoorState(request.getDoorState());
        cmd.setLockState(request.getLockState());
        cmd.setRelayState(request.getRelayState());
        cmd.setInitialMeterWh(request.getInitialMeterWh());
        cmd.setOccurredAt(
                request.getOccurredAt() != null ? request.getOccurredAt() : clock.instant());
        sessionPort.recordHardwareEvent(cmd);
    }

    public void processTelemetry(TelemetryEventRequest request) {
        TelemetryPort.TelemetryIngestCommand cmd = new TelemetryPort.TelemetryIngestCommand();
        cmd.setDeviceId(request.getDeviceId());
        cmd.setSessionId(request.getSessionId());
        cmd.setVoltageV(request.getVoltageV());
        cmd.setCurrentA(request.getCurrentA());
        cmd.setPowerW(request.getPowerW());
        cmd.setEnergyWh(request.getEnergyWh());
        cmd.setReadingType(
                request.getReadingType() != null ? request.getReadingType() : "PERIODIC");
        cmd.setRecordedAt(
                request.getRecordedAt() != null ? request.getRecordedAt() : clock.instant());
        telemetryPort.ingest(cmd);
    }

    private TapEventOutcomeResponse executeTapFlow(TapEventRequest request, String idempotencyKey) {
        log.info(
                "Processing tap event: deviceId={}, cardUidHash={}, idempotencyKey={}",
                request.getDeviceId(),
                SensitiveDataMasker.mask(request.getCardUidHash()),
                SensitiveDataMasker.mask(idempotencyKey));

        Optional<RegistryPort.DeviceContextDto> deviceCtxOpt =
                registryPort.resolveDeviceContext(request.getDeviceId());
        if (deviceCtxOpt.isEmpty()) {
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    null,
                    "ERR_UNKNOWN_DEVICE",
                    "Perangkat tidak dikenal pada Device Registry",
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        RegistryPort.DeviceContextDto deviceCtx = deviceCtxOpt.get();
        if (!deviceCtx.isAllowedToTransact()) {
            String rejection =
                    deviceCtx.getRejectionCode() != null
                            ? deviceCtx.getRejectionCode()
                            : "REJECTED_DEVICE_REVOKED";
            if (!"REVOKED".equalsIgnoreCase(deviceCtx.getDeviceStatus())) {
                recordTapSafe(
                        deviceCtx,
                        request.getCardUidHash(),
                        null,
                        TapType.TAP_IN.name(),
                        rejection,
                        "Perangkat atau loker tidak diizinkan bertransaksi",
                        idempotencyKey);
                sendErrorDisplaySafe(deviceCtx.getDeviceId(), "Loker Tidak Tersedia", rejection);
            }
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    null,
                    rejection,
                    "Perangkat atau loker tidak diizinkan bertransaksi",
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        SessionPort.SessionContextDto sessionCtx =
                sessionPort.checkContext(request.getCardUidHash(), null, deviceCtx.getLockerId());
        String action = sessionCtx.getDeterminedAction();

        if (!sessionCtx.isCanProceed()) {
            String rejection =
                    sessionCtx.getRejectionCode() != null
                            ? sessionCtx.getRejectionCode()
                            : "REJECTED_LOCKER_OCCUPIED";
            String tapType = action != null ? action : TapType.TAP_IN.name();
            recordTapSafe(
                    deviceCtx,
                    request.getCardUidHash(),
                    null,
                    tapType,
                    rejection,
                    "Tap ditolak berdasarkan konteks sesi",
                    idempotencyKey);
            sendErrorDisplaySafe(deviceCtx.getDeviceId(), "Tap Ditolak", rejection);
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    tapType,
                    rejection,
                    "Tap ditolak berdasarkan konteks sesi",
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        if (TapType.TAP_OUT.name().equalsIgnoreCase(action)) {
            return handleTapOut(request, idempotencyKey, deviceCtx, sessionCtx);
        }
        return handleTapIn(request, idempotencyKey, deviceCtx);
    }

    private TapEventOutcomeResponse handleTapIn(
            TapEventRequest request,
            String idempotencyKey,
            RegistryPort.DeviceContextDto deviceCtx) {
        BillingPort.ActiveTariffDto tariff;
        try {
            tariff = billingPort.getActiveTariff();
        } catch (CoreException ex) {
            sendErrorDisplaySafe(
                    deviceCtx.getDeviceId(),
                    "Layanan Tidak Tersedia",
                    "Konfigurasi tarif belum tersedia");
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    TapType.TAP_IN.name(),
                    "ERR_TARIFF_UNAVAILABLE",
                    "Tarif aktif tidak tersedia",
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        CardPort.VerifyCardResultDto verify =
                cardPort.verifyForTapIn(request.getCardUidHash(), tariff.getMinBalanceRequiredRp());
        if (!verify.isValid()) {
            String rejection =
                    verify.getRejectionCode() != null
                            ? verify.getRejectionCode()
                            : "REJECTED_UNREGISTERED_CARD";
            String msg =
                    verify.getMessage() != null ? verify.getMessage() : "Verifikasi kartu ditolak";
            recordTapSafe(
                    deviceCtx,
                    request.getCardUidHash(),
                    verify.getCardId(),
                    TapType.TAP_IN.name(),
                    rejection,
                    msg,
                    idempotencyKey);
            sendErrorDisplaySafe(deviceCtx.getDeviceId(), "Kartu Ditolak", msg);
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    TapType.TAP_IN.name(),
                    rejection,
                    msg,
                    null,
                    null,
                    null,
                    verify.getCurrentBalance(),
                    null);
        }

        SessionPort.StartSessionCommand startCmd = new SessionPort.StartSessionCommand();
        startCmd.setCardId(verify.getCardId());
        startCmd.setCardUidHash(request.getCardUidHash());
        startCmd.setStationId(deviceCtx.getStationId());
        startCmd.setLockerId(deviceCtx.getLockerId());
        startCmd.setDeviceId(deviceCtx.getDeviceId());
        startCmd.setTariffId(tariff.getId());
        startCmd.setIdempotencyKey(idempotencyKey);

        SessionPort.StartSessionResultDto started = sessionPort.startSession(startCmd);

        recordTapSafe(
                deviceCtx,
                request.getCardUidHash(),
                verify.getCardId(),
                TapType.TAP_IN.name(),
                "SUCCESS",
                "Sesi pengisian berhasil dimulai",
                idempotencyKey);

        String commandId =
                deviceMessagingPort.publishCommand(
                        deviceCtx.getDeviceId(),
                        CommandAction.START_SESSION,
                        Map.of(
                                "sessionId", started.getSessionId().toString(),
                                "lockerId", deviceCtx.getLockerId().toString()));
        deviceMessagingPort.publishDisplay(
                deviceCtx.getDeviceId(),
                DisplayScreenType.CHARGING_IN_PROGRESS,
                "Silakan Masukkan Perangkat",
                "Tutup pintu loker untuk memulai pengisian.",
                Map.of("sessionId", started.getSessionId().toString()));

        return new TapEventOutcomeResponse(
                true,
                false,
                TapType.TAP_IN.name(),
                "SUCCESS",
                "Sesi pengisian berhasil dimulai",
                started.getSessionId(),
                commandId,
                null,
                verify.getCurrentBalance(),
                null);
    }

    private TapEventOutcomeResponse handleTapOut(
            TapEventRequest request,
            String idempotencyKey,
            RegistryPort.DeviceContextDto deviceCtx,
            SessionPort.SessionContextDto sessionCtx) {
        SessionPort.ActiveSessionDto active = sessionCtx.getActiveSession();
        if (active == null) {
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    TapType.TAP_OUT.name(),
                    "ERR_ACTIVE_SESSION_MISSING",
                    "Konteks sesi aktif tidak ditemukan",
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        BigDecimal initialMeter = active.getInitialMeterWh();
        BigDecimal finalMeter = request.getCurrentEnergyWh();
        if (initialMeter == null || finalMeter == null || finalMeter.compareTo(initialMeter) < 0) {
            String msg =
                    "Pembacaan meter energi tidak valid; diperlukan pemeriksaan petugas sebelum penagihan";
            log.warn(
                    "Invalid energy meter snapshot on Tap Out: sessionId={}, initialMeterWh={}, finalMeterWh={}",
                    active.getSessionId(),
                    initialMeter,
                    finalMeter);
            sendErrorDisplaySafe(
                    deviceCtx.getDeviceId(), "Pemeriksaan Diperlukan", "Hubungi petugas loker.");
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    TapType.TAP_OUT.name(),
                    "ERR_INVALID_ENERGY_METER",
                    msg,
                    active.getSessionId(),
                    null,
                    null,
                    null,
                    null);
        }

        Instant endTime =
                request.getOccurredAt() != null ? request.getOccurredAt() : clock.instant();
        Instant rentalStart =
                active.getRentalStartedAt() != null
                        ? active.getRentalStartedAt()
                        : active.getStartTime();

        BillingPort.CalculateBillCommand billCmd = new BillingPort.CalculateBillCommand();
        billCmd.setSessionId(active.getSessionId());
        billCmd.setTariffId(active.getTariffId());
        billCmd.setSessionStatus("COMPLETED");
        billCmd.setRentalStartedAt(rentalStart);
        billCmd.setEndTime(endTime);
        billCmd.setInitialMeterWh(initialMeter);
        billCmd.setFinalMeterWh(finalMeter);
        billCmd.setMeterValid(true);

        BillingPort.BillCalculationDto bill = billingPort.calculateBill(billCmd);

        String chargeKey = "charge:" + active.getSessionId() + ":" + idempotencyKey;
        CardPort.ChargeCardResultDto charge =
                cardPort.charge(
                        active.getCardId(),
                        active.getSessionId(),
                        bill.getTotalCostRp(),
                        chargeKey);

        if (!charge.isPaymentSuccess()) {
            String failureMsg =
                    charge.getMessage() != null
                            ? charge.getMessage()
                            : "Saldo tidak mencukupi untuk menyelesaikan sesi";
            recordTapSafe(
                    deviceCtx,
                    request.getCardUidHash(),
                    active.getCardId(),
                    TapType.TAP_OUT.name(),
                    "REJECTED_LOW_BALANCE",
                    failureMsg,
                    idempotencyKey);
            Map<String, Object> displayData = new HashMap<>();
            displayData.put("requiredAmountRp", bill.getTotalCostRp());
            if (charge.getShortfallAmount() != null) {
                displayData.put("shortfallAmountRp", charge.getShortfallAmount());
            }
            deviceMessagingPort.publishDisplay(
                    deviceCtx.getDeviceId(),
                    DisplayScreenType.ERROR_MESSAGE,
                    "Saldo Tidak Cukup",
                    failureMsg,
                    displayData);
            return new TapEventOutcomeResponse(
                    false,
                    false,
                    TapType.TAP_OUT.name(),
                    "REJECTED_LOW_BALANCE",
                    failureMsg,
                    active.getSessionId(),
                    null,
                    bill.getTotalCostRp(),
                    charge.getBalanceAfter(),
                    bill.getTotalEnergyWh());
        }

        SessionPort.CompleteSessionCommand completeCmd = new SessionPort.CompleteSessionCommand();
        completeCmd.setEndTime(endTime);
        completeCmd.setFinalMeterWh(finalMeter);
        completeCmd.setFinalMeterRecordedAt(endTime);
        completeCmd.setTotalEnergyWh(bill.getTotalEnergyWh());
        completeCmd.setDurationSeconds(bill.getRentalDurationSeconds());
        completeCmd.setBaseCostRp(bill.getBaseCostRp());
        completeCmd.setRentalCostRp(bill.getRentalCostRp());
        completeCmd.setEnergyCostRp(bill.getEnergyCostRp());
        completeCmd.setTotalCostRp(bill.getTotalCostRp());
        completeCmd.setEstimatedPlnCostRp(bill.getEstimatedPlnCostRp());
        completeCmd.setIdempotencyKey(chargeKey);
        completeCmd.setCardUidHash(request.getCardUidHash());

        sessionPort.completeSession(active.getSessionId(), completeCmd);

        recordTapSafe(
                deviceCtx,
                request.getCardUidHash(),
                active.getCardId(),
                TapType.TAP_OUT.name(),
                "SUCCESS",
                "Sesi selesai dan pembayaran berhasil",
                idempotencyKey);

        String commandId =
                deviceMessagingPort.publishCommand(
                        deviceCtx.getDeviceId(),
                        CommandAction.STOP_SESSION,
                        Map.of(
                                "sessionId", active.getSessionId().toString(),
                                "lockerId", deviceCtx.getLockerId().toString()));

        Map<String, Object> receipt = new HashMap<>();
        receipt.put("sessionId", active.getSessionId().toString());
        receipt.put("durationSeconds", bill.getRentalDurationSeconds());
        receipt.put("totalEnergyWh", bill.getTotalEnergyWh());
        receipt.put("baseCostRp", bill.getBaseCostRp());
        receipt.put("rentalCostRp", bill.getRentalCostRp());
        receipt.put("energyCostRp", bill.getEnergyCostRp());
        receipt.put("totalCostRp", bill.getTotalCostRp());
        receipt.put("remainingBalanceRp", charge.getBalanceAfter());
        deviceMessagingPort.publishDisplay(
                deviceCtx.getDeviceId(),
                DisplayScreenType.TAP_OUT_SUMMARY,
                "Terima Kasih",
                "Total: Rp"
                        + bill.getTotalCostRp()
                        + " | Sisa saldo: Rp"
                        + charge.getBalanceAfter(),
                receipt);

        AnalyticsPort.CompletedSessionFact fact = new AnalyticsPort.CompletedSessionFact();
        fact.setSessionId(active.getSessionId());
        fact.setStationId(active.getStationId());
        fact.setLockerId(active.getLockerId());
        fact.setCardId(active.getCardId());
        fact.setDurationSeconds(bill.getRentalDurationSeconds());
        fact.setTotalEnergyWh(bill.getTotalEnergyWh());
        fact.setTotalCostRp(bill.getTotalCostRp());
        fact.setEstimatedPlnCostRp(bill.getEstimatedPlnCostRp());
        fact.setCompletedAt(endTime);
        analyticsPort.ingestCompletedSession(fact);

        return new TapEventOutcomeResponse(
                true,
                false,
                TapType.TAP_OUT.name(),
                "SUCCESS",
                "Sesi selesai dan pembayaran berhasil",
                active.getSessionId(),
                commandId,
                bill.getTotalCostRp(),
                charge.getBalanceAfter(),
                bill.getTotalEnergyWh());
    }

    private void recordTapSafe(
            RegistryPort.DeviceContextDto deviceCtx,
            String cardUidHash,
            UUID cardId,
            String tapType,
            String result,
            String message,
            String idempotencyKey) {
        SessionPort.TapEventRecordCommand cmd = new SessionPort.TapEventRecordCommand();
        cmd.setDeviceId(deviceCtx.getDeviceId());
        cmd.setLockerId(deviceCtx.getLockerId());
        cmd.setStationId(deviceCtx.getStationId());
        cmd.setCardUidHash(cardUidHash);
        cmd.setCardId(cardId);
        cmd.setTapType(tapType);
        cmd.setResult(result);
        cmd.setMessage(message);
        cmd.setIdempotencyKey(idempotencyKey);
        sessionPort.recordTapEvent(cmd);
    }

    private void sendErrorDisplaySafe(UUID deviceId, String title, String message) {
        try {
            deviceMessagingPort.publishDisplay(
                    deviceId, DisplayScreenType.ERROR_MESSAGE, title, message, Map.of());
        } catch (Exception ex) {
            log.warn("Non-fatal display publish failure: deviceId={}", deviceId);
        }
    }
}
