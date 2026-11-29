package com.cazka.core;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cazka.core.integration.analytics.AnalyticsPort;
import com.cazka.core.integration.billing.BillingPort;
import com.cazka.core.integration.card.CardPort;
import com.cazka.core.integration.device.DeviceMessagingPort;
import com.cazka.core.integration.registry.RegistryPort;
import com.cazka.core.integration.session.SessionPort;
import com.cazka.core.integration.telemetry.TelemetryPort;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class CoreOrchestrationIntegrationTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private RegistryPort registryPort;
    @MockitoBean private SessionPort sessionPort;
    @MockitoBean private BillingPort billingPort;
    @MockitoBean private CardPort cardPort;
    @MockitoBean private TelemetryPort telemetryPort;
    @MockitoBean private AnalyticsPort analyticsPort;
    @MockitoBean private DeviceMessagingPort deviceMessagingPort;

    @DynamicPropertySource
    static void jwtProps(DynamicPropertyRegistry registry) {
        registry.add("cazka.security.jwt.public-key", TestJwtSupport::publicKeyPem);
    }

    @Test
    void tapInHappyPathAndDuplicateReplayAreIdempotent() throws Exception {
        UUID deviceId = UUID.randomUUID();
        UUID lockerId = UUID.randomUUID();
        UUID stationId = UUID.randomUUID();
        UUID tariffId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String idemKey = "tap-in-" + UUID.randomUUID();

        RegistryPort.DeviceContextDto devCtx = activeDeviceContext(deviceId, lockerId, stationId);
        when(registryPort.resolveDeviceContext(deviceId)).thenReturn(Optional.of(devCtx));

        SessionPort.SessionContextDto sesCtx = new SessionPort.SessionContextDto();
        sesCtx.setDeterminedAction("TAP_IN");
        sesCtx.setCanProceed(true);
        when(sessionPort.checkContext("hash-card-001", null, lockerId)).thenReturn(sesCtx);

        BillingPort.ActiveTariffDto tariff = new BillingPort.ActiveTariffDto();
        tariff.setId(tariffId);
        tariff.setMinBalanceRequiredRp(5000L);
        when(billingPort.getActiveTariff()).thenReturn(tariff);

        CardPort.VerifyCardResultDto verifyRes = new CardPort.VerifyCardResultDto();
        verifyRes.setValid(true);
        verifyRes.setCardId(cardId);
        verifyRes.setCurrentBalance(25000L);
        when(cardPort.verifyForTapIn("hash-card-001", 5000L)).thenReturn(verifyRes);

        when(sessionPort.startSession(any()))
                .thenReturn(
                        new SessionPort.StartSessionResultDto(
                                sessionId, "ACTIVE", Instant.parse("2026-05-03T10:00:00Z")));
        when(deviceMessagingPort.publishCommand(
                        eq(deviceId), eq(CommandAction.START_SESSION), any()))
                .thenReturn("cmd-start-1");

        String body =
                """
                {
                  "deviceId": "%s",
                  "cardUidHash": "hash-card-001",
                  "idempotencyKey": "%s"
                }
                """
                        .formatted(deviceId, idemKey);

        mockMvc.perform(
                        post("/internal/v1/iot/tap")
                                .header("X-Request-Id", "req-tapin-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req-tapin-1"))
                .andExpect(jsonPath("$.data.accepted").value(true))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.tapType").value("TAP_IN"))
                .andExpect(jsonPath("$.data.sessionId").value(sessionId.toString()))
                .andExpect(jsonPath("$.data.commandId").value("cmd-start-1"));

        // Duplicate QoS 1 replay returns same outcome without calling startSession again
        mockMvc.perform(
                        post("/internal/v1/iot/tap")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accepted").value(true))
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.sessionId").value(sessionId.toString()));

        verify(sessionPort, times(1)).startSession(any());
        verify(cardPort, never()).charge(any(), any(), anyLong(), any());
    }

    @Test
    void tapOutHappyPathChargesCompletesPublishesAndForwardsAnalytics() throws Exception {
        UUID deviceId = UUID.randomUUID();
        UUID lockerId = UUID.randomUUID();
        UUID stationId = UUID.randomUUID();
        UUID tariffId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String idemKey = "tap-out-" + UUID.randomUUID();

        when(registryPort.resolveDeviceContext(deviceId))
                .thenReturn(Optional.of(activeDeviceContext(deviceId, lockerId, stationId)));

        SessionPort.ActiveSessionDto active = new SessionPort.ActiveSessionDto();
        active.setSessionId(sessionId);
        active.setStatus("ACTIVE");
        active.setStationId(stationId);
        active.setLockerId(lockerId);
        active.setDeviceId(deviceId);
        active.setTariffId(tariffId);
        active.setCardId(cardId);
        active.setStartTime(Instant.parse("2026-05-03T10:00:00Z"));
        active.setRentalStartedAt(Instant.parse("2026-05-03T10:01:00Z"));
        active.setInitialMeterWh(new BigDecimal("100.00"));

        SessionPort.SessionContextDto sesCtx = new SessionPort.SessionContextDto();
        sesCtx.setDeterminedAction("TAP_OUT");
        sesCtx.setCanProceed(true);
        sesCtx.setActiveSession(active);
        when(sessionPort.checkContext("hash-owner-001", null, lockerId)).thenReturn(sesCtx);

        BillingPort.BillCalculationDto bill = new BillingPort.BillCalculationDto();
        bill.setSessionId(sessionId);
        bill.setTariffId(tariffId);
        bill.setRentalDurationSeconds(1800);
        bill.setRentalMinutes(30);
        bill.setTotalEnergyWh(new BigDecimal("25.50"));
        bill.setBaseCostRp(2000L);
        bill.setRentalCostRp(3000L);
        bill.setEnergyCostRp(500L);
        bill.setTotalCostRp(5500L);
        bill.setEstimatedPlnCostRp(50L);
        when(billingPort.calculateBill(any())).thenReturn(bill);

        CardPort.ChargeCardResultDto charge = new CardPort.ChargeCardResultDto();
        charge.setPaymentSuccess(true);
        charge.setTransactionId(UUID.randomUUID());
        charge.setBalanceBefore(25000L);
        charge.setBalanceAfter(19500L);
        when(cardPort.charge(eq(cardId), eq(sessionId), eq(5500L), any())).thenReturn(charge);

        when(sessionPort.completeSession(eq(sessionId), any()))
                .thenReturn(
                        new SessionPort.CompleteSessionResultDto(
                                sessionId,
                                "COMPLETED",
                                1800,
                                5500L,
                                Instant.parse("2026-05-03T10:31:00Z")));
        when(deviceMessagingPort.publishCommand(
                        eq(deviceId), eq(CommandAction.STOP_SESSION), any()))
                .thenReturn("cmd-stop-1");

        String body =
                """
                {
                  "deviceId": "%s",
                  "cardUidHash": "hash-owner-001",
                  "idempotencyKey": "%s",
                  "currentEnergyWh": 125.50,
                  "occurredAt": "2026-05-03T10:31:00Z"
                }
                """
                        .formatted(deviceId, idemKey);

        mockMvc.perform(
                        post("/internal/v1/iot/tap")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accepted").value(true))
                .andExpect(jsonPath("$.data.tapType").value("TAP_OUT"))
                .andExpect(jsonPath("$.data.totalCostRp").value(5500))
                .andExpect(jsonPath("$.data.remainingBalanceRp").value(19500))
                .andExpect(jsonPath("$.data.commandId").value("cmd-stop-1"));

        verify(sessionPort, times(1)).completeSession(eq(sessionId), any());
        verify(analyticsPort, times(1)).ingestCompletedSession(any());
        verify(deviceMessagingPort, times(1))
                .publishDisplay(
                        eq(deviceId), eq(DisplayScreenType.TAP_OUT_SUMMARY), any(), any(), any());
    }

    @Test
    void tapOutInsufficientBalanceKeepsSessionActiveAndDoesNotUnlock() throws Exception {
        UUID deviceId = UUID.randomUUID();
        UUID lockerId = UUID.randomUUID();
        UUID stationId = UUID.randomUUID();
        UUID tariffId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        when(registryPort.resolveDeviceContext(deviceId))
                .thenReturn(Optional.of(activeDeviceContext(deviceId, lockerId, stationId)));

        SessionPort.ActiveSessionDto active = new SessionPort.ActiveSessionDto();
        active.setSessionId(sessionId);
        active.setStatus("ACTIVE");
        active.setStationId(stationId);
        active.setLockerId(lockerId);
        active.setDeviceId(deviceId);
        active.setTariffId(tariffId);
        active.setCardId(cardId);
        active.setStartTime(Instant.parse("2026-05-03T10:00:00Z"));
        active.setInitialMeterWh(new BigDecimal("100.00"));

        SessionPort.SessionContextDto sesCtx = new SessionPort.SessionContextDto();
        sesCtx.setDeterminedAction("TAP_OUT");
        sesCtx.setCanProceed(true);
        sesCtx.setActiveSession(active);
        when(sessionPort.checkContext("hash-poor-001", null, lockerId)).thenReturn(sesCtx);

        BillingPort.BillCalculationDto bill = new BillingPort.BillCalculationDto();
        bill.setTotalCostRp(12000L);
        bill.setTotalEnergyWh(new BigDecimal("10.00"));
        when(billingPort.calculateBill(any())).thenReturn(bill);

        CardPort.ChargeCardResultDto failedCharge = new CardPort.ChargeCardResultDto();
        failedCharge.setPaymentSuccess(false);
        failedCharge.setFailureCode("INSUFFICIENT_BALANCE");
        failedCharge.setBalanceAfter(3000L);
        failedCharge.setShortfallAmount(9000L);
        when(cardPort.charge(eq(cardId), eq(sessionId), eq(12000L), any()))
                .thenReturn(failedCharge);

        String body =
                """
                {
                  "deviceId": "%s",
                  "cardUidHash": "hash-poor-001",
                  "idempotencyKey": "tap-out-low-%s",
                  "currentEnergyWh": 110.00
                }
                """
                        .formatted(deviceId, UUID.randomUUID());

        mockMvc.perform(
                        post("/internal/v1/iot/tap")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accepted").value(false))
                .andExpect(jsonPath("$.data.resultCode").value("REJECTED_LOW_BALANCE"));

        verify(sessionPort, never()).completeSession(any(), any());
        verify(deviceMessagingPort, never())
                .publishCommand(eq(deviceId), eq(CommandAction.STOP_SESSION), any());
    }

    @Test
    void manualUnlockValidatesReasonDeviceAndForceClosesWithoutCharging() throws Exception {
        UUID lockerId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String operatorToken = TestJwtSupport.token("operator1", "OPERATOR");

        // Unauthenticated -> 401
        mockMvc.perform(post("/api/v1/lockers/{lockerId}/manual-unlock", lockerId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ERR_UNAUTHORIZED"));

        // Short reason -> 400 ERR_REASON_REQUIRED
        mockMvc.perform(
                        post("/api/v1/lockers/{lockerId}/manual-unlock", lockerId)
                                .header("Authorization", "Bearer " + operatorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ERR_REASON_REQUIRED"));

        // No active device -> 422 ERR_NO_ACTIVE_DEVICE
        when(registryPort.resolveActiveDeviceByLocker(lockerId)).thenReturn(Optional.empty());
        mockMvc.perform(
                        post("/api/v1/lockers/{lockerId}/manual-unlock", lockerId)
                                .header("Authorization", "Bearer " + operatorToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"reason\":\"Pengguna kehilangan kartu dan sudah diverifikasi.\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ERR_NO_ACTIVE_DEVICE"));

        // Happy path with active session force-closed (Rp0 waiver, no card charge)
        when(registryPort.resolveActiveDeviceByLocker(lockerId))
                .thenReturn(
                        Optional.of(
                                new RegistryPort.LockerActiveDeviceDto(
                                        lockerId, deviceId, "ACTIVE")));
        SessionPort.ActiveSessionDto active = new SessionPort.ActiveSessionDto();
        active.setSessionId(sessionId);
        SessionPort.SessionContextDto ctx = new SessionPort.SessionContextDto();
        ctx.setActiveSession(active);
        when(sessionPort.checkContext(null, null, lockerId)).thenReturn(ctx);
        when(sessionPort.forceCloseSession(sessionId))
                .thenReturn(
                        new SessionPort.CompleteSessionResultDto(
                                sessionId, "FORCE_CLOSED_ADMIN", 100, 0L, Instant.now()));
        when(deviceMessagingPort.publishCommand(
                        eq(deviceId), eq(CommandAction.ADMIN_UNLOCK), any()))
                .thenReturn("cmd-unlock-99");

        mockMvc.perform(
                        post("/api/v1/lockers/{lockerId}/manual-unlock", lockerId)
                                .header("Authorization", "Bearer " + operatorToken)
                                .header("X-Request-Id", "req-unlock-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"reason\":\"Pengguna kehilangan kartu, identitas HP telah diverifikasi petugas.\",\"forceCompleteActiveSession\":true}"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req-unlock-1"))
                .andExpect(jsonPath("$.code").value("MANUAL_UNLOCK_SENT"))
                .andExpect(jsonPath("$.data.commandId").value("cmd-unlock-99"))
                .andExpect(jsonPath("$.data.action").value("ADMIN_UNLOCK"))
                .andExpect(jsonPath("$.data.forceClosedSessionId").value(sessionId.toString()));

        verify(sessionPort, times(1)).forceCloseSession(sessionId);
        verify(cardPort, never()).charge(any(), any(), anyLong(), any());
    }

    @Test
    void lockerServiceStatusRejectsOccupiedAndUpdatesViaRegistry() throws Exception {
        UUID lockerId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        String ownerToken = TestJwtSupport.token("owner1", "OWNER");

        // Occupied locker -> 409 ERR_LOCKER_CURRENTLY_OCCUPIED
        SessionPort.ActiveSessionDto active = new SessionPort.ActiveSessionDto();
        active.setSessionId(UUID.randomUUID());
        SessionPort.SessionContextDto occupiedCtx = new SessionPort.SessionContextDto();
        occupiedCtx.setActiveSession(active);
        when(sessionPort.checkContext(null, null, lockerId)).thenReturn(occupiedCtx);

        mockMvc.perform(
                        patch("/api/v1/lockers/{lockerId}/service-status", lockerId)
                                .header("Authorization", "Bearer " + ownerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"status\":\"OUT_OF_SERVICE\",\"reason\":\"Perbaikan kabel\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ERR_LOCKER_CURRENTLY_OCCUPIED"));

        // Available locker -> updates Registry & sends SET_OUT_OF_SERVICE
        SessionPort.SessionContextDto freeCtx = new SessionPort.SessionContextDto();
        freeCtx.setActiveSession(null);
        when(sessionPort.checkContext(null, null, lockerId)).thenReturn(freeCtx);
        when(registryPort.updateLockerServiceStatus(
                        eq(lockerId), eq("OUT_OF_SERVICE"), eq("Perbaikan kabel"), any()))
                .thenReturn(
                        new RegistryPort.LockerServiceStatusUpdateResult(
                                lockerId, "OUT_OF_SERVICE", "Perbaikan kabel", Instant.now()));
        when(registryPort.resolveActiveDeviceByLocker(lockerId))
                .thenReturn(
                        Optional.of(
                                new RegistryPort.LockerActiveDeviceDto(
                                        lockerId, deviceId, "ACTIVE")));
        when(deviceMessagingPort.publishCommand(
                        eq(deviceId), eq(CommandAction.SET_OUT_OF_SERVICE), any()))
                .thenReturn("cmd-oos-1");

        mockMvc.perform(
                        patch("/api/v1/lockers/{lockerId}/service-status", lockerId)
                                .header("Authorization", "Bearer " + ownerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"status\":\"OUT_OF_SERVICE\",\"reason\":\"Perbaikan kabel\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("LOCKER_STATUS_CHANGED"))
                .andExpect(jsonPath("$.data.status").value("OUT_OF_SERVICE"))
                .andExpect(jsonPath("$.data.mqttCommandSent").value(true));
    }

    private RegistryPort.DeviceContextDto activeDeviceContext(
            UUID deviceId, UUID lockerId, UUID stationId) {
        RegistryPort.DeviceContextDto ctx = new RegistryPort.DeviceContextDto();
        ctx.setDeviceId(deviceId);
        ctx.setDeviceStatus("ACTIVE");
        ctx.setLockerId(lockerId);
        ctx.setLockerLabel("L-01");
        ctx.setLockerStatus("ACTIVE");
        ctx.setStationId(stationId);
        ctx.setStationName("Station A");
        ctx.setStationStatus("ACTIVE");
        ctx.setAllowedToTransact(true);
        return ctx;
    }
}
