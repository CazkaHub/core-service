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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class TapOrchestrationService {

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
    private final ConcurrentHashMap<String, Object> inFlightTapLocks = new ConcurrentHashMap<>();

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

        Object keyLock = inFlightTapLocks.computeIfAbsent(idempotencyKey, _ -> new Object());
        try {
            synchronized (keyLock) {
                TapEventOutcomeResponse doubleChecked = processedTaps.get(idempotencyKey);
                if (doubleChecked != null) {
                    log.info(
                            "Concurrent duplicate MQTT-01 tap ignored: deviceId={}, idempotencyKey={}",
                            request.getDeviceId(),
                            SensitiveDataMasker.mask(idempotencyKey));
                    return doubleChecked.asDuplicate();
                }

                TapEventOutcomeResponse outcome = executeTapFlow(request, idempotencyKey);
                if (processedTaps.size() >= MAX_IDEMPOTENCY_CACHE_SIZE) {
                    processedTaps.clear();
                }
                processedTaps.put(idempotencyKey, outcome);
                return outcome;
            }
        } finally {
            inFlightTapLocks.remove(idempotencyKey, keyLock);
        }
    }

    public void processHardwareState(HardwareStateEventRequest request) {
        log.info(
                "Processing MQTT-02 hardware state: deviceId={}, doorState={}, lockState={}, relayState={}, triggerEvent={}, initialMeterWh={}",
                request.getDeviceId(),
                request.getDoorState(),
                request.getLockState(),
                request.getRelayState(),
                request.getTriggerEvent(),
                request.getInitialMeterWh());

        RegistryPort.DeviceContextDto deviceCtx =
                registryPort
                        .resolveDeviceContext(request.getDeviceId())
                        .orElseThrow(() -> {
                            log.warn(
                                    "Rejected hardware state from unknown device: deviceId={}",
                                    request.getDeviceId());
                            return new CoreException(
                                    "ERR_UNKNOWN_DEVICE",
                                    "Perangkat tidak terdaftar di Device Registry",
                                    HttpStatus.NOT_FOUND);
                        });

        if ("REVOKED".equalsIgnoreCase(deviceCtx.getDeviceStatus())) {
            log.warn(
                    "Rejected hardware state from REVOKED device: deviceId={}, lockerId={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId());
            throw new CoreException(
                    "ERR_DEVICE_REVOKED",
                    "Perangkat berstatus REVOKED tidak dapat mengirim hardware state",
                    HttpStatus.FORBIDDEN);
        }

        String previousLockerId = MDC.get("lockerId");
        String previousStationId = MDC.get("stationId");
        putIfPresent("lockerId", deviceCtx.getLockerId());
        putIfPresent("stationId", deviceCtx.getStationId());
        try {
            SessionPort.HardwareEventCommand cmd =
                    SessionPort.HardwareEventCommand.builder()
                            .deviceId(deviceCtx.getDeviceId())
                            .lockerId(deviceCtx.getLockerId())
                            .stationId(deviceCtx.getStationId())
                            .doorState(request.getDoorState())
                            .lockState(request.getLockState())
                            .relayState(request.getRelayState())
                            .initialMeterWh(request.getInitialMeterWh())
                            .occurredAt(
                                    request.getOccurredAt() != null
                                            ? request.getOccurredAt()
                                            : clock.instant())
                            .build();
            sessionPort.recordHardwareEvent(cmd);
            log.info(
                    "Forwarded hardware state to Session Service: deviceId={}, lockerId={}, stationId={}, doorState={}, lockState={}, relayState={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    deviceCtx.getStationId(),
                    request.getDoorState(),
                    request.getLockState(),
                    request.getRelayState());
        } finally {
            restoreMdc("lockerId", previousLockerId);
            restoreMdc("stationId", previousStationId);
        }
    }

    public void processTelemetry(TelemetryEventRequest request) {
        String readingType =
                request.getReadingType() != null ? request.getReadingType() : "PERIODIC";
        log.info(
                "Processing MQTT-03 telemetry: deviceId={}, sessionId={}, voltageV={}, currentA={}, powerW={}, energyWh={}, readingType={}",
                request.getDeviceId(),
                request.getSessionId(),
                request.getVoltageV(),
                request.getCurrentA(),
                request.getPowerW(),
                request.getEnergyWh(),
                readingType);
        TelemetryPort.TelemetryIngestCommand cmd =
                TelemetryPort.TelemetryIngestCommand.builder()
                        .deviceId(request.getDeviceId())
                        .sessionId(request.getSessionId())
                        .voltageV(request.getVoltageV())
                        .currentA(request.getCurrentA())
                        .powerW(request.getPowerW())
                        .energyWh(request.getEnergyWh())
                        .readingType(readingType)
                        .recordedAt(
                                request.getRecordedAt() != null
                                        ? request.getRecordedAt()
                                        : clock.instant())
                        .build();
        telemetryPort.ingest(cmd);
        log.info(
                "Forwarded MQTT-03 telemetry to Telemetry Service: deviceId={}, sessionId={}, powerW={}, energyWh={}, readingType={}",
                request.getDeviceId(),
                request.getSessionId(),
                request.getPowerW(),
                request.getEnergyWh(),
                readingType);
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
            log.warn("Rejected tap from unknown device: deviceId={}", request.getDeviceId());
            return TapEventOutcomeResponse.builder()
                    .accepted(false)
                    .duplicate(false)
                    .resultCode("ERR_UNKNOWN_DEVICE")
                    .message("Perangkat tidak dikenal pada Device Registry")
                    .build();
        }

        RegistryPort.DeviceContextDto deviceCtx = deviceCtxOpt.get();
        log.info(
                "Resolved device context from Device Registry: deviceId={}, lockerId={}, stationId={}, deviceStatus={}, lockerStatus={}, allowedToTransact={}",
                deviceCtx.getDeviceId(),
                deviceCtx.getLockerId(),
                deviceCtx.getStationId(),
                deviceCtx.getDeviceStatus(),
                deviceCtx.getLockerStatus(),
                deviceCtx.isAllowedToTransact());
        String previousLockerId = MDC.get("lockerId");
        String previousStationId = MDC.get("stationId");
        putIfPresent("lockerId", deviceCtx.getLockerId());
        putIfPresent("stationId", deviceCtx.getStationId());
        try {
            if (!deviceCtx.isAllowedToTransact()) {
                String rejection =
                        deviceCtx.getRejectionCode() != null
                                ? deviceCtx.getRejectionCode()
                                : "REJECTED_DEVICE_REVOKED";
                log.warn(
                        "Rejected tap because device/locker is not allowed to transact: deviceId={}, lockerId={}, deviceStatus={}, lockerStatus={}, rejectionCode={}",
                        deviceCtx.getDeviceId(),
                        deviceCtx.getLockerId(),
                        deviceCtx.getDeviceStatus(),
                        deviceCtx.getLockerStatus(),
                        rejection);
                if (!"REVOKED".equalsIgnoreCase(deviceCtx.getDeviceStatus())) {
                    recordTapSafe(
                            deviceCtx,
                            request.getCardUidHash(),
                            null,
                            TapType.TAP_IN.name(),
                            rejection,
                            "Perangkat atau loker tidak diizinkan bertransaksi",
                            idempotencyKey);
                    sendErrorDisplaySafe(
                            deviceCtx.getDeviceId(), "Loker Tidak Tersedia", rejection);
                }
                return TapEventOutcomeResponse.builder()
                        .accepted(false)
                        .duplicate(false)
                        .resultCode(rejection)
                        .message("Perangkat atau loker tidak diizinkan bertransaksi")
                        .build();
            }

            SessionPort.SessionContextDto sessionCtx =
                    sessionPort.checkContext(
                            request.getCardUidHash(), null, deviceCtx.getLockerId());
            String action = sessionCtx.getDeterminedAction();
            log.info(
                    "Classified tap from Session context: deviceId={}, lockerId={}, determinedAction={}, canProceed={}, rejectionCode={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    action,
                    sessionCtx.isCanProceed(),
                    sessionCtx.getRejectionCode());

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
                return TapEventOutcomeResponse.builder()
                        .accepted(false)
                        .duplicate(false)
                        .tapType(tapType)
                        .resultCode(rejection)
                        .message("Tap ditolak berdasarkan konteks sesi")
                        .build();
            }

            if (TapType.TAP_OUT.name().equalsIgnoreCase(action)) {
                return handleTapOut(request, idempotencyKey, deviceCtx, sessionCtx);
            }
            return handleTapIn(request, idempotencyKey, deviceCtx);
        } finally {
            restoreMdc("lockerId", previousLockerId);
            restoreMdc("stationId", previousStationId);
        }
    }

    private TapEventOutcomeResponse handleTapIn(
            TapEventRequest request,
            String idempotencyKey,
            RegistryPort.DeviceContextDto deviceCtx) {
        BillingPort.ActiveTariffDto tariff;
        try {
            tariff = billingPort.getActiveTariff();
            log.info(
                    "Fetched active tariff from Billing Service: deviceId={}, lockerId={}, tariffId={}, minBalanceRequiredRp={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    tariff.getId(),
                    tariff.getMinBalanceRequiredRp());
        } catch (CoreException ex) {
            log.error(
                    "Active tariff unavailable during Tap In: deviceId={}, lockerId={}, errorCode={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    ex.getErrorCode());
            sendErrorDisplaySafe(
                    deviceCtx.getDeviceId(),
                    "Layanan Tidak Tersedia",
                    "Konfigurasi tarif belum tersedia");
            return TapEventOutcomeResponse.builder()
                    .accepted(false)
                    .duplicate(false)
                    .tapType(TapType.TAP_IN.name())
                    .resultCode("ERR_TARIFF_UNAVAILABLE")
                    .message("Tarif aktif tidak tersedia")
                    .build();
        }

        CardPort.VerifyCardResultDto verify =
                cardPort.verifyForTapIn(request.getCardUidHash(), tariff.getMinBalanceRequiredRp());
        log.info(
                "Verified card for Tap In via Card Service: deviceId={}, lockerId={}, cardId={}, valid={}, currentBalanceRp={}, rejectionCode={}",
                deviceCtx.getDeviceId(),
                deviceCtx.getLockerId(),
                verify.getCardId(),
                verify.isValid(),
                verify.getCurrentBalance(),
                verify.getRejectionCode());
        if (!verify.isValid()) {
            String rejection =
                    verify.getRejectionCode() != null
                            ? verify.getRejectionCode()
                            : "REJECTED_UNREGISTERED_CARD";
            String msg =
                    verify.getMessage() != null ? verify.getMessage() : "Verifikasi kartu ditolak";
            log.warn(
                    "Tap In card verification rejected: deviceId={}, lockerId={}, cardId={}, cardUidHash={}, rejectionCode={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    verify.getCardId(),
                    SensitiveDataMasker.mask(request.getCardUidHash()),
                    rejection);
            recordTapSafe(
                    deviceCtx,
                    request.getCardUidHash(),
                    verify.getCardId(),
                    TapType.TAP_IN.name(),
                    rejection,
                    msg,
                    idempotencyKey);
            sendErrorDisplaySafe(deviceCtx.getDeviceId(), "Kartu Ditolak", msg);
            return TapEventOutcomeResponse.builder()
                    .accepted(false)
                    .duplicate(false)
                    .tapType(TapType.TAP_IN.name())
                    .resultCode(rejection)
                    .message(msg)
                    .remainingBalanceRp(verify.getCurrentBalance())
                    .build();
        }

        SessionPort.StartSessionCommand startCmd =
                SessionPort.StartSessionCommand.builder()
                        .cardId(verify.getCardId())
                        .cardUidHash(request.getCardUidHash())
                        .stationId(deviceCtx.getStationId())
                        .lockerId(deviceCtx.getLockerId())
                        .deviceId(deviceCtx.getDeviceId())
                        .tariffId(tariff.getId())
                        .idempotencyKey(idempotencyKey)
                        .build();

        SessionPort.StartSessionResultDto started = sessionPort.startSession(startCmd);
        log.info(
                "Started charging session in Session Service: deviceId={}, lockerId={}, sessionId={}, status={}",
                deviceCtx.getDeviceId(),
                deviceCtx.getLockerId(),
                started.getSessionId(),
                started.getStatus());

        String previousSessionId = MDC.get("sessionId");
        putIfPresent("sessionId", started.getSessionId());
        try {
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

            log.info(
                    "Tap In orchestration succeeded: deviceId={}, lockerId={}, sessionId={}, tariffId={}, commandId={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    started.getSessionId(),
                    tariff.getId(),
                    commandId);

            return TapEventOutcomeResponse.builder()
                    .accepted(true)
                    .duplicate(false)
                    .tapType(TapType.TAP_IN.name())
                    .resultCode("SUCCESS")
                    .message("Sesi pengisian berhasil dimulai")
                    .sessionId(started.getSessionId())
                    .commandId(commandId)
                    .remainingBalanceRp(verify.getCurrentBalance())
                    .build();
        } finally {
            restoreMdc("sessionId", previousSessionId);
        }
    }

    private TapEventOutcomeResponse handleTapOut(
            TapEventRequest request,
            String idempotencyKey,
            RegistryPort.DeviceContextDto deviceCtx,
            SessionPort.SessionContextDto sessionCtx) {
        SessionPort.ActiveSessionDto active = sessionCtx.getActiveSession();
        if (active == null) {
            log.warn(
                    "Tap Out rejected because activeSession payload is missing: deviceId={}, lockerId={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId());
            return TapEventOutcomeResponse.builder()
                    .accepted(false)
                    .duplicate(false)
                    .tapType(TapType.TAP_OUT.name())
                    .resultCode("ERR_ACTIVE_SESSION_MISSING")
                    .message("Konteks sesi aktif tidak ditemukan")
                    .build();
        }

        String previousSessionId = MDC.get("sessionId");
        putIfPresent("sessionId", active.getSessionId());
        try {
            BigDecimal initialMeter = active.getInitialMeterWh();
            BigDecimal finalMeter = request.getCurrentEnergyWh();
            if (initialMeter == null
                    || finalMeter == null
                    || finalMeter.compareTo(initialMeter) < 0) {
                String msg =
                        "Pembacaan meter energi tidak valid; diperlukan pemeriksaan petugas sebelum penagihan";
                log.warn(
                        "Invalid energy meter snapshot on Tap Out: sessionId={}, initialMeterWh={}, finalMeterWh={}",
                        active.getSessionId(),
                        initialMeter,
                        finalMeter);
                sendErrorDisplaySafe(
                        deviceCtx.getDeviceId(),
                        "Pemeriksaan Diperlukan",
                        "Hubungi petugas loker.");
                return TapEventOutcomeResponse.builder()
                        .accepted(false)
                        .duplicate(false)
                        .tapType(TapType.TAP_OUT.name())
                        .resultCode("ERR_INVALID_ENERGY_METER")
                        .message(msg)
                        .sessionId(active.getSessionId())
                        .build();
            }

            Instant endTime =
                    request.getOccurredAt() != null ? request.getOccurredAt() : clock.instant();
            Instant rentalStart =
                    active.getRentalStartedAt() != null
                            ? active.getRentalStartedAt()
                            : active.getStartTime();

            BillingPort.CalculateBillCommand billCmd =
                    BillingPort.CalculateBillCommand.builder()
                            .sessionId(active.getSessionId())
                            .tariffId(active.getTariffId())
                            .sessionStatus("COMPLETED")
                            .rentalStartedAt(rentalStart)
                            .endTime(endTime)
                            .initialMeterWh(initialMeter)
                            .finalMeterWh(finalMeter)
                            .meterValid(true)
                            .build();

            BillingPort.BillCalculationDto bill = billingPort.calculateBill(billCmd);
            log.info(
                    "Calculated Tap Out bill: sessionId={}, tariffId={}, totalEnergyWh={}, totalCostRp={}",
                    active.getSessionId(),
                    active.getTariffId(),
                    bill.getTotalEnergyWh(),
                    bill.getTotalCostRp());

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
                log.warn(
                        "Tap Out charge rejected due to insufficient balance: sessionId={}, requiredAmountRp={}, shortfallAmountRp={}, failureCode={}",
                        active.getSessionId(),
                        bill.getTotalCostRp(),
                        charge.getShortfallAmount(),
                        charge.getFailureCode());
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
                return TapEventOutcomeResponse.builder()
                        .accepted(false)
                        .duplicate(false)
                        .tapType(TapType.TAP_OUT.name())
                        .resultCode("REJECTED_LOW_BALANCE")
                        .message(failureMsg)
                        .sessionId(active.getSessionId())
                        .totalCostRp(bill.getTotalCostRp())
                        .remainingBalanceRp(charge.getBalanceAfter())
                        .totalEnergyWh(bill.getTotalEnergyWh())
                        .build();
            }

            log.info(
                    "Tap Out card charge succeeded: sessionId={}, transactionId={}, amountRp={}, balanceAfterRp={}, idempotentReplay={}",
                    active.getSessionId(),
                    charge.getTransactionId(),
                    bill.getTotalCostRp(),
                    charge.getBalanceAfter(),
                    charge.getIdempotentReplay());

            SessionPort.CompleteSessionCommand completeCmd =
                    SessionPort.CompleteSessionCommand.builder()
                            .endTime(endTime)
                            .finalMeterWh(finalMeter)
                            .finalMeterRecordedAt(endTime)
                            .totalEnergyWh(bill.getTotalEnergyWh())
                            .durationSeconds(bill.getRentalDurationSeconds())
                            .baseCostRp(bill.getBaseCostRp())
                            .rentalCostRp(bill.getRentalCostRp())
                            .energyCostRp(bill.getEnergyCostRp())
                            .totalCostRp(bill.getTotalCostRp())
                            .estimatedPlnCostRp(bill.getEstimatedPlnCostRp())
                            .idempotencyKey(chargeKey)
                            .cardUidHash(request.getCardUidHash())
                            .build();

            sessionPort.completeSession(active.getSessionId(), completeCmd);
            log.info(
                    "Completed session in Session Service: deviceId={}, lockerId={}, sessionId={}, totalCostRp={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    active.getSessionId(),
                    bill.getTotalCostRp());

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

            AnalyticsPort.CompletedSessionFact fact =
                    AnalyticsPort.CompletedSessionFact.builder()
                            .sessionId(active.getSessionId())
                            .stationId(active.getStationId())
                            .lockerId(active.getLockerId())
                            .cardId(active.getCardId())
                            .durationSeconds(bill.getRentalDurationSeconds())
                            .totalEnergyWh(bill.getTotalEnergyWh())
                            .totalCostRp(bill.getTotalCostRp())
                            .estimatedPlnCostRp(bill.getEstimatedPlnCostRp())
                            .completedAt(endTime)
                            .build();
            analyticsPort.ingestCompletedSession(fact);

            log.info(
                    "Tap Out orchestration succeeded: deviceId={}, lockerId={}, sessionId={}, commandId={}, totalCostRp={}, remainingBalanceRp={}",
                    deviceCtx.getDeviceId(),
                    deviceCtx.getLockerId(),
                    active.getSessionId(),
                    commandId,
                    bill.getTotalCostRp(),
                    charge.getBalanceAfter());

            return TapEventOutcomeResponse.builder()
                    .accepted(true)
                    .duplicate(false)
                    .tapType(TapType.TAP_OUT.name())
                    .resultCode("SUCCESS")
                    .message("Sesi selesai dan pembayaran berhasil")
                    .sessionId(active.getSessionId())
                    .commandId(commandId)
                    .totalCostRp(bill.getTotalCostRp())
                    .remainingBalanceRp(charge.getBalanceAfter())
                    .totalEnergyWh(bill.getTotalEnergyWh())
                    .build();
        } finally {
            restoreMdc("sessionId", previousSessionId);
        }
    }

    private void recordTapSafe(
            RegistryPort.DeviceContextDto deviceCtx,
            String cardUidHash,
            UUID cardId,
            String tapType,
            String result,
            String message,
            String idempotencyKey) {
        SessionPort.TapEventRecordCommand cmd =
                SessionPort.TapEventRecordCommand.builder()
                        .deviceId(deviceCtx.getDeviceId())
                        .lockerId(deviceCtx.getLockerId())
                        .stationId(deviceCtx.getStationId())
                        .cardUidHash(cardUidHash)
                        .cardId(cardId)
                        .tapType(tapType)
                        .result(result)
                        .message(message)
                        .idempotencyKey(idempotencyKey)
                        .build();
        sessionPort.recordTapEvent(cmd);
        log.info(
                "Recorded tap event in Session Service: deviceId={}, lockerId={}, tapType={}, result={}",
                deviceCtx.getDeviceId(),
                deviceCtx.getLockerId(),
                tapType,
                result);
    }

    private void sendErrorDisplaySafe(UUID deviceId, String title, String message) {
        try {
            deviceMessagingPort.publishDisplay(
                    deviceId, DisplayScreenType.ERROR_MESSAGE, title, message, Map.of());
        } catch (Exception ex) {
            log.warn(
                    "Non-fatal display publish failure: deviceId={}, error={}",
                    deviceId,
                    ex.getMessage());
        }
    }

    private static void putIfPresent(String key, UUID value) {
        if (value != null) {
            MDC.put(key, value.toString());
        }
    }

    private static void restoreMdc(String key, String previousValue) {
        if (previousValue == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previousValue);
        }
    }
}
