package com.cazka.core.integration.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cazka.core.config.AwsIotProperties;
import com.cazka.core.integration.analytics.AnalyticsPort;
import com.cazka.core.integration.billing.BillingPort;
import com.cazka.core.integration.card.CardPort;
import com.cazka.core.integration.registry.RegistryPort;
import com.cazka.core.integration.session.SessionPort;
import com.cazka.core.integration.telemetry.TelemetryPort;
import com.cazka.core.tap.application.TapOrchestrationService;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.eclipse.paho.client.mqttv3.IMqttClient;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end verification of AWS IoT Core MQTT communication between ESP32 and Core Service:
 * inbound MQTT-01/02/03 messages automatically trigger {@link TapOrchestrationService} and publish
 * MQTT-04 commands and MQTT-05 displays back to the requesting ESP32 device topics with PRD QoS.
 */
class AwsIotMqttEndToEndFlowTest {

    private IMqttClient mqttClient;
    private RegistryPort registryPort;
    private SessionPort sessionPort;
    private BillingPort billingPort;
    private CardPort cardPort;
    private TelemetryPort telemetryPort;
    private AnalyticsPort analyticsPort;
    private ObjectMapper objectMapper;
    private AwsIotMqttDeviceMessagingAdapter mqttAdapter;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        mqttClient = mock(IMqttClient.class);
        when(mqttClient.isConnected()).thenReturn(true);
        when(mqttClient.getClientId()).thenReturn("cazka-core-service-e2e");

        registryPort = mock(RegistryPort.class);
        sessionPort = mock(SessionPort.class);
        billingPort = mock(BillingPort.class);
        cardPort = mock(CardPort.class);
        telemetryPort = mock(TelemetryPort.class);
        analyticsPort = mock(AnalyticsPort.class);

        objectMapper = new ObjectMapper();
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);

        ObjectProvider<TapOrchestrationService> provider = mock(ObjectProvider.class);
        mqttAdapter =
                new AwsIotMqttDeviceMessagingAdapter(
                        new AwsIotProperties(), objectMapper, provider, validator, fixedClock);
        mqttAdapter.configureForTest(mqttClient, directExecutor());

        TapOrchestrationService orchestrationService =
                new TapOrchestrationService(
                        registryPort,
                        sessionPort,
                        billingPort,
                        cardPort,
                        telemetryPort,
                        analyticsPort,
                        mqttAdapter,
                        fixedClock);
        when(provider.getObject()).thenReturn(orchestrationService);
    }

    @Test
    void mqttTapInAutomaticallyPublishesCommandAndDisplayToRequestingDeviceAndDeduplicatesQos1()
            throws Exception {
        UUID deviceId = UUID.randomUUID();
        UUID lockerId = UUID.randomUUID();
        UUID stationId = UUID.randomUUID();
        UUID tariffId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String cardHash = "c".repeat(64);
        String idemKey = "mqtt-tap-in-" + UUID.randomUUID();

        when(registryPort.resolveDeviceContext(deviceId))
                .thenReturn(
                        Optional.of(
                                RegistryPort.DeviceContextDto.builder()
                                        .deviceId(deviceId)
                                        .deviceStatus("ACTIVE")
                                        .lockerId(lockerId)
                                        .lockerStatus("ACTIVE")
                                        .stationId(stationId)
                                        .stationStatus("ACTIVE")
                                        .allowedToTransact(true)
                                        .build()));
        when(sessionPort.checkContext(cardHash, null, lockerId))
                .thenReturn(
                        SessionPort.SessionContextDto.builder()
                                .determinedAction("TAP_IN")
                                .canProceed(true)
                                .build());
        when(billingPort.getActiveTariff())
                .thenReturn(
                        BillingPort.ActiveTariffDto.builder()
                                .id(tariffId)
                                .minBalanceRequiredRp(5000L)
                                .build());
        when(cardPort.verifyForTapIn(cardHash, 5000L))
                .thenReturn(
                        CardPort.VerifyCardResultDto.builder()
                                .valid(true)
                                .cardId(cardId)
                                .currentBalance(30000L)
                                .build());
        when(sessionPort.startSession(any()))
                .thenReturn(
                        SessionPort.StartSessionResultDto.builder()
                                .sessionId(sessionId)
                                .status("ACTIVE")
                                .startTime(Instant.parse("2026-12-04T10:00:00Z"))
                                .build());

        String tapJson =
                """
                {
                  "cardUidHash": "%s",
                  "idempotencyKey": "%s"
                }
                """
                        .formatted(cardHash, idemKey);

        MqttMessage firstDelivery = new MqttMessage(tapJson.getBytes(StandardCharsets.UTF_8));
        firstDelivery.setQos(1);
        mqttAdapter.messageArrived("chargelocker/v1/up/" + deviceId + "/tap", firstDelivery);

        // Simulate QoS 1 duplicate redelivery from AWS IoT Core
        MqttMessage duplicateDelivery = new MqttMessage(tapJson.getBytes(StandardCharsets.UTF_8));
        duplicateDelivery.setQos(1);
        mqttAdapter.messageArrived("chargelocker/v1/up/" + deviceId + "/tap", duplicateDelivery);

        // Session started only once despite QoS 1 duplicate delivery
        verify(sessionPort, times(1)).startSession(any());

        // Verify MQTT-04 START_SESSION (QoS 1, non-retained) published to requesting ESP32
        ArgumentCaptor<MqttMessage> cmdCaptor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(mqttClient, times(1))
                .publish(eq("chargelocker/v1/down/" + deviceId + "/command"), cmdCaptor.capture());
        assertThat(cmdCaptor.getValue().getQos()).isEqualTo(1);
        assertThat(cmdCaptor.getValue().isRetained()).isFalse();
        JsonNode cmdBody = objectMapper.readTree(cmdCaptor.getValue().getPayload());
        assertThat(cmdBody.path("action").asString()).isEqualTo("START_SESSION");
        assertThat(cmdBody.path("metadata").path("sessionId").asString())
                .isEqualTo(sessionId.toString());

        // Verify MQTT-05 CHARGING_IN_PROGRESS (QoS 1, retained) published to requesting ESP32
        ArgumentCaptor<MqttMessage> dispCaptor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(mqttClient, times(1))
                .publish(eq("chargelocker/v1/down/" + deviceId + "/display"), dispCaptor.capture());
        assertThat(dispCaptor.getValue().getQos()).isEqualTo(1);
        assertThat(dispCaptor.getValue().isRetained()).isTrue();
        JsonNode dispBody = objectMapper.readTree(dispCaptor.getValue().getPayload());
        assertThat(dispBody.path("screenType").asString()).isEqualTo("CHARGING_IN_PROGRESS");
    }

    @Test
    void mqttTapOutAutomaticallyChargesCompletesAndPublishesStopCommandAndReceiptViaMqtt()
            throws Exception {
        UUID deviceId = UUID.randomUUID();
        UUID lockerId = UUID.randomUUID();
        UUID stationId = UUID.randomUUID();
        UUID tariffId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String cardHash = "d".repeat(64);

        when(registryPort.resolveDeviceContext(deviceId))
                .thenReturn(
                        Optional.of(
                                RegistryPort.DeviceContextDto.builder()
                                        .deviceId(deviceId)
                                        .deviceStatus("ACTIVE")
                                        .lockerId(lockerId)
                                        .lockerStatus("ACTIVE")
                                        .stationId(stationId)
                                        .stationStatus("ACTIVE")
                                        .allowedToTransact(true)
                                        .build()));
        when(sessionPort.checkContext(cardHash, null, lockerId))
                .thenReturn(
                        SessionPort.SessionContextDto.builder()
                                .determinedAction("TAP_OUT")
                                .canProceed(true)
                                .activeSession(
                                        SessionPort.ActiveSessionDto.builder()
                                                .sessionId(sessionId)
                                                .status("ACTIVE")
                                                .stationId(stationId)
                                                .lockerId(lockerId)
                                                .deviceId(deviceId)
                                                .tariffId(tariffId)
                                                .cardId(cardId)
                                                .startTime(Instant.parse("2026-12-04T09:30:00Z"))
                                                .rentalStartedAt(
                                                        Instant.parse("2026-12-04T09:31:00Z"))
                                                .initialMeterWh(new BigDecimal("10.00"))
                                                .build())
                                .build());
        when(billingPort.calculateBill(any()))
                .thenReturn(
                        BillingPort.BillCalculationDto.builder()
                                .sessionId(sessionId)
                                .tariffId(tariffId)
                                .rentalDurationSeconds(1740)
                                .rentalMinutes(29)
                                .totalEnergyWh(new BigDecimal("15.50"))
                                .baseCostRp(2000L)
                                .rentalCostRp(2900L)
                                .energyCostRp(310L)
                                .totalCostRp(5210L)
                                .estimatedPlnCostRp(30L)
                                .build());
        when(cardPort.charge(eq(cardId), eq(sessionId), eq(5210L), any()))
                .thenReturn(
                        CardPort.ChargeCardResultDto.builder()
                                .paymentSuccess(true)
                                .transactionId(UUID.randomUUID())
                                .balanceBefore(30000L)
                                .balanceAfter(24790L)
                                .build());
        when(sessionPort.completeSession(eq(sessionId), any()))
                .thenReturn(
                        SessionPort.CompleteSessionResultDto.builder()
                                .sessionId(sessionId)
                                .status("COMPLETED")
                                .durationSeconds(1740)
                                .totalCostRp(5210L)
                                .endTime(Instant.parse("2026-12-04T10:00:00Z"))
                                .build());

        String tapOutJson =
                """
                {
                  "cardUidHash": "%s",
                  "idempotencyKey": "mqtt-tap-out-1",
                  "currentEnergyWh": 25.50,
                  "occurredAt": "2026-12-04T10:00:00Z"
                }
                """
                        .formatted(cardHash);
        MqttMessage tapOutMsg = new MqttMessage(tapOutJson.getBytes(StandardCharsets.UTF_8));
        tapOutMsg.setQos(1);
        mqttAdapter.messageArrived(
                "chargelocker/v1/up/cazka-esp32-" + deviceId + "/tap", tapOutMsg);

        verify(sessionPort, times(1)).completeSession(eq(sessionId), any());
        verify(analyticsPort, times(1)).ingestCompletedSession(any());

        ArgumentCaptor<MqttMessage> cmdCaptor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(mqttClient, times(1))
                .publish(eq("chargelocker/v1/down/" + deviceId + "/command"), cmdCaptor.capture());
        assertThat(cmdCaptor.getValue().getQos()).isEqualTo(1);
        assertThat(cmdCaptor.getValue().isRetained()).isFalse();
        assertThat(
                        objectMapper
                                .readTree(cmdCaptor.getValue().getPayload())
                                .path("action")
                                .asString())
                .isEqualTo("STOP_SESSION");

        ArgumentCaptor<MqttMessage> dispCaptor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(mqttClient, times(1))
                .publish(eq("chargelocker/v1/down/" + deviceId + "/display"), dispCaptor.capture());
        assertThat(dispCaptor.getValue().getQos()).isEqualTo(1);
        assertThat(dispCaptor.getValue().isRetained()).isTrue();
        JsonNode receipt = objectMapper.readTree(dispCaptor.getValue().getPayload());
        assertThat(receipt.path("screenType").asString()).isEqualTo("TAP_OUT_SUMMARY");
        assertThat(receipt.path("data").path("totalCostRp").asLong()).isEqualTo(5210L);
        assertThat(receipt.path("data").path("remainingBalanceRp").asLong()).isEqualTo(24790L);
    }

    @Test
    void mqttHardwareStateAndTelemetryAutomaticallyForwardToDownstreamServices() {
        UUID deviceId = UUID.randomUUID();
        UUID lockerId = UUID.randomUUID();
        UUID stationId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        when(registryPort.resolveDeviceContext(deviceId))
                .thenReturn(
                        Optional.of(
                                RegistryPort.DeviceContextDto.builder()
                                        .deviceId(deviceId)
                                        .deviceStatus("ACTIVE")
                                        .lockerId(lockerId)
                                        .stationId(stationId)
                                        .allowedToTransact(true)
                                        .build()));

        // MQTT-02 hardware-state
        String stateJson =
                """
                {
                  "doorState": "CLOSED",
                  "lockState": "LOCKED",
                  "relayState": "ON",
                  "triggerEvent": "RELAY_CHANGED",
                  "initialMeterWh": 10.00
                }
                """;
        MqttMessage stateMsg = new MqttMessage(stateJson.getBytes(StandardCharsets.UTF_8));
        stateMsg.setQos(1);
        stateMsg.setRetained(true);
        mqttAdapter.messageArrived("chargelocker/v1/up/" + deviceId + "/hardware-state", stateMsg);

        ArgumentCaptor<SessionPort.HardwareEventCommand> hwCaptor =
                ArgumentCaptor.forClass(SessionPort.HardwareEventCommand.class);
        verify(sessionPort, times(1)).recordHardwareEvent(hwCaptor.capture());
        assertThat(hwCaptor.getValue().getLockerId()).isEqualTo(lockerId);
        assertThat(hwCaptor.getValue().getRelayState()).isEqualTo("ON");
        assertThat(hwCaptor.getValue().getInitialMeterWh())
                .isEqualByComparingTo(new BigDecimal("10.00"));

        // MQTT-03 telemetry
        String telemetryJson =
                """
                {
                  "sessionId": "%s",
                  "voltageV": 221.4,
                  "currentA": 0.950,
                  "powerW": 210.33,
                  "energyWh": 14.20
                }
                """
                        .formatted(sessionId);
        MqttMessage telemetryMsg = new MqttMessage(telemetryJson.getBytes(StandardCharsets.UTF_8));
        telemetryMsg.setQos(0);
        mqttAdapter.messageArrived("chargelocker/v1/up/" + deviceId + "/telemetry", telemetryMsg);

        ArgumentCaptor<TelemetryPort.TelemetryIngestCommand> telCaptor =
                ArgumentCaptor.forClass(TelemetryPort.TelemetryIngestCommand.class);
        verify(telemetryPort, times(1)).ingest(telCaptor.capture());
        assertThat(telCaptor.getValue().getDeviceId()).isEqualTo(deviceId);
        assertThat(telCaptor.getValue().getSessionId()).isEqualTo(sessionId);
        assertThat(telCaptor.getValue().getReadingType()).isEqualTo("PERIODIC");
    }

    private static ExecutorService directExecutor() {
        return new AbstractExecutorService() {
            private volatile boolean shutdown;

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @Override
            public List<Runnable> shutdownNow() {
                shutdown = true;
                return List.of();
            }

            @Override
            public boolean isShutdown() {
                return shutdown;
            }

            @Override
            public boolean isTerminated() {
                return shutdown;
            }

            @Override
            public boolean awaitTermination(long timeout, TimeUnit unit) {
                return true;
            }

            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
    }
}
