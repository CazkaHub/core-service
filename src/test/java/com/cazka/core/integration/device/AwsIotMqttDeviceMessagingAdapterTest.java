package com.cazka.core.integration.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.AwsIotProperties;
import com.cazka.core.integration.card.CardPort;
import com.cazka.core.integration.registry.RegistryPort;
import com.cazka.core.tap.api.dto.HardwareStateEventRequest;
import com.cazka.core.tap.api.dto.TapEventOutcomeResponse;
import com.cazka.core.tap.api.dto.TapEventRequest;
import com.cazka.core.tap.api.dto.TelemetryEventRequest;
import com.cazka.core.tap.application.TapOrchestrationService;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.eclipse.paho.client.mqttv3.IMqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class AwsIotMqttDeviceMessagingAdapterTest {

    private IMqttClient mqttClient;
    private TapOrchestrationService tapOrchestrationService;
    private ObjectMapper objectMapper;
    private AwsIotMqttDeviceMessagingAdapter adapter;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        mqttClient = mock(IMqttClient.class);
        when(mqttClient.isConnected()).thenReturn(true);
        when(mqttClient.getClientId()).thenReturn("cazka-core-service-test");

        tapOrchestrationService = mock(TapOrchestrationService.class);
        when(tapOrchestrationService.processTap(any()))
                .thenReturn(
                        TapEventOutcomeResponse.builder()
                                .accepted(true)
                                .tapType("TAP_IN")
                                .resultCode("SUCCESS")
                                .build());

        ObjectProvider<TapOrchestrationService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(tapOrchestrationService);

        objectMapper = new ObjectMapper();
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-03T16:00:00Z"), ZoneOffset.UTC);

        adapter =
                new AwsIotMqttDeviceMessagingAdapter(
                        new AwsIotProperties(), objectMapper, provider, validator, fixedClock);
        adapter.configureForTest(mqttClient, directExecutor());
    }

    @Test
    void publishCommandUsesMqtt04TopicQos1NonRetained() throws Exception {
        UUID deviceId = UUID.randomUUID();
        String commandId =
                adapter.publishCommand(
                        deviceId, CommandAction.START_SESSION, Map.of("sessionId", "s-1"));

        ArgumentCaptor<MqttMessage> msgCaptor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(mqttClient)
                .publish(eq("chargelocker/v1/down/" + deviceId + "/command"), msgCaptor.capture());

        MqttMessage published = msgCaptor.getValue();
        assertThat(published.getQos()).isEqualTo(1);
        assertThat(published.isRetained()).isFalse();

        JsonNode body = objectMapper.readTree(published.getPayload());
        assertThat(body.path("commandId").asString()).isEqualTo(commandId);
        assertThat(body.path("deviceId").asString()).isEqualTo(deviceId.toString());
        assertThat(body.path("action").asString()).isEqualTo("START_SESSION");
        assertThat(body.path("metadata").path("sessionId").asString()).isEqualTo("s-1");
    }

    @Test
    void publishDisplayUsesMqtt05TopicQos1Retained() throws Exception {
        UUID deviceId = UUID.randomUUID();
        adapter.publishDisplay(
                deviceId,
                DisplayScreenType.IDLE_AVAILABLE,
                "Siap Digunakan",
                "Tap kartu Anda",
                Map.of("locker", "L-01"));

        ArgumentCaptor<MqttMessage> msgCaptor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(mqttClient)
                .publish(eq("chargelocker/v1/down/" + deviceId + "/display"), msgCaptor.capture());

        MqttMessage published = msgCaptor.getValue();
        assertThat(published.getQos()).isEqualTo(1);
        assertThat(published.isRetained()).isTrue();

        JsonNode body = objectMapper.readTree(published.getPayload());
        assertThat(body.path("deviceId").asString()).isEqualTo(deviceId.toString());
        assertThat(body.path("screenType").asString()).isEqualTo("IDLE_AVAILABLE");
        assertThat(body.path("title").asString()).isEqualTo("Siap Digunakan");
        assertThat(body.path("message").asString()).isEqualTo("Tap kartu Anda");
    }

    @Test
    void publishCommandThrows503WhenMqttDisconnected() {
        when(mqttClient.isConnected()).thenReturn(false);

        assertThatThrownBy(() ->
                        adapter.publishCommand(
                                UUID.randomUUID(), CommandAction.ADMIN_UNLOCK, Map.of()))
                .isInstanceOf(CoreException.class)
                .satisfies(ex -> {
                    CoreException ce = (CoreException) ex;
                    assertThat(ce.getErrorCode()).isEqualTo("ERR_MQTT_PUBLISH_FAILED");
                    assertThat(ce.getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void connectCompleteSubscribesOnceAndResubscribesOnReconnect() throws Exception {
        String uri = "ssl://test-ats.iot.ap-southeast-1.amazonaws.com:8883";
        adapter.connectComplete(false, uri);
        // Duplicate initial connect callback does not send redundant SUBSCRIBE packet
        adapter.connectComplete(false, uri);

        ArgumentCaptor<String[]> topicsCaptor = ArgumentCaptor.forClass(String[].class);
        ArgumentCaptor<int[]> qosCaptor = ArgumentCaptor.forClass(int[].class);
        verify(mqttClient, times(1)).subscribe(topicsCaptor.capture(), qosCaptor.capture());

        assertThat(topicsCaptor.getValue())
                .containsExactly(
                        "chargelocker/v1/up/+/tap",
                        "chargelocker/v1/up/+/hardware-state",
                        "chargelocker/v1/up/+/telemetry");
        assertThat(qosCaptor.getValue()).containsExactly(1, 1, 0);

        // Connection lost + automatic reconnect re-subscribes all uplink topics
        adapter.connectionLost(new RuntimeException("broker timeout"));
        adapter.connectComplete(true, uri);
        verify(mqttClient, times(2)).subscribe(any(String[].class), any(int[].class));
    }

    @Test
    void messageArrivedRoutesTapHardwareStateAndTelemetryAutomatically() {
        UUID deviceId = UUID.randomUUID();

        // MQTT-01 tap with cazka-esp32- prefix in topic (QoS 1)
        String tapJson =
                """
                {
                  "cardUidHash": "%s",
                  "idempotencyKey": "tap-key-001",
                  "currentEnergyWh": 12.50
                }
                """
                        .formatted("a".repeat(64));
        MqttMessage tapMsg = new MqttMessage(tapJson.getBytes(StandardCharsets.UTF_8));
        tapMsg.setQos(1);
        adapter.messageArrived("chargelocker/v1/up/cazka-esp32-" + deviceId + "/tap", tapMsg);

        ArgumentCaptor<TapEventRequest> tapCaptor = ArgumentCaptor.forClass(TapEventRequest.class);
        verify(tapOrchestrationService).processTap(tapCaptor.capture());
        assertThat(tapCaptor.getValue().getDeviceId()).isEqualTo(deviceId);
        assertThat(tapCaptor.getValue().getIdempotencyKey()).isEqualTo("tap-key-001");

        // MQTT-02 hardware-state (QoS 1, retained=true)
        String stateJson =
                """
                {
                  "doorState": "CLOSED",
                  "lockState": "LOCKED",
                  "relayState": "ON",
                  "triggerEvent": "DOOR_CLOSED",
                  "initialMeterWh": 100.00
                }
                """;
        MqttMessage stateMsg = new MqttMessage(stateJson.getBytes(StandardCharsets.UTF_8));
        stateMsg.setQos(1);
        stateMsg.setRetained(true);
        adapter.messageArrived("chargelocker/v1/up/" + deviceId + "/hardware-state", stateMsg);

        ArgumentCaptor<HardwareStateEventRequest> stateCaptor =
                ArgumentCaptor.forClass(HardwareStateEventRequest.class);
        verify(tapOrchestrationService).processHardwareState(stateCaptor.capture());
        assertThat(stateCaptor.getValue().getDeviceId()).isEqualTo(deviceId);
        assertThat(stateCaptor.getValue().getRelayState()).isEqualTo("ON");

        // MQTT-03 telemetry (QoS 0)
        String telemetryJson =
                """
                {
                  "voltageV": 220.5,
                  "currentA": 1.250,
                  "powerW": 275.63,
                  "energyWh": 105.40
                }
                """;
        MqttMessage telemetryMsg = new MqttMessage(telemetryJson.getBytes(StandardCharsets.UTF_8));
        telemetryMsg.setQos(0);
        adapter.messageArrived("chargelocker/v1/up/" + deviceId + "/telemetry", telemetryMsg);

        ArgumentCaptor<TelemetryEventRequest> telemetryCaptor =
                ArgumentCaptor.forClass(TelemetryEventRequest.class);
        verify(tapOrchestrationService).processTelemetry(telemetryCaptor.capture());
        assertThat(telemetryCaptor.getValue().getDeviceId()).isEqualTo(deviceId);
        assertThat(telemetryCaptor.getValue().getPowerW())
                .isEqualByComparingTo(new BigDecimal("275.63"));
    }

    @Test
    void handleInboundRejectsMalformedPayloadsWithoutInvokingOrchestration() {
        UUID deviceId = UUID.randomUUID();

        // Missing idempotencyKey in MQTT-01 tap
        adapter.handleInboundMessage(
                "chargelocker/v1/up/" + deviceId + "/tap",
                "{\"cardUidHash\":\"abc\"}".getBytes(StandardCharsets.UTF_8));

        // Missing relayState in MQTT-02 hardware-state
        adapter.handleInboundMessage(
                "chargelocker/v1/up/" + deviceId + "/hardware-state",
                "{\"doorState\":\"CLOSED\",\"lockState\":\"LOCKED\"}"
                        .getBytes(StandardCharsets.UTF_8));

        // Negative voltageV in MQTT-03 telemetry
        adapter.handleInboundMessage(
                "chargelocker/v1/up/" + deviceId + "/telemetry",
                "{\"voltageV\":-5.0,\"currentA\":1.0,\"powerW\":10.0,\"energyWh\":1.0}"
                        .getBytes(StandardCharsets.UTF_8));

        verify(tapOrchestrationService, never()).processTap(any());
        verify(tapOrchestrationService, never()).processHardwareState(any());
        verify(tapOrchestrationService, never()).processTelemetry(any());
    }

    @Test
    void handleInboundRejectsSpoofedPayloadDeviceIdMismatch() {
        UUID topicDeviceId = UUID.randomUUID();
        UUID spoofedDeviceId = UUID.randomUUID();
        String tapJson =
                """
                {
                  "deviceId": "%s",
                  "cardUidHash": "%s",
                  "idempotencyKey": "tap-spoof-1"
                }
                """
                        .formatted(spoofedDeviceId, "b".repeat(64));

        adapter.handleInboundMessage(
                "chargelocker/v1/up/" + topicDeviceId + "/tap",
                tapJson.getBytes(StandardCharsets.UTF_8));

        verify(tapOrchestrationService, never()).processTap(any());
    }

    @Test
    void lombokPortDtosPreserveExactJsonBooleanPropertyNames() throws Exception {
        RegistryPort.DeviceContextDto devCtx =
                objectMapper.readValue(
                        "{\"isAllowedToTransact\":true,\"deviceStatus\":\"ACTIVE\"}",
                        RegistryPort.DeviceContextDto.class);
        assertThat(devCtx.isAllowedToTransact()).isTrue();

        CardPort.VerifyCardResultDto verifyDto =
                objectMapper.readValue(
                        "{\"isValid\":true,\"currentBalance\":15000}",
                        CardPort.VerifyCardResultDto.class);
        assertThat(verifyDto.isValid()).isTrue();

        CardPort.ChargeCardResultDto chargeDto =
                objectMapper.readValue(
                        "{\"paymentSuccess\":true,\"isIdempotentReplay\":true,\"balanceAfter\":10000}",
                        CardPort.ChargeCardResultDto.class);
        assertThat(chargeDto.isPaymentSuccess()).isTrue();
        assertThat(chargeDto.getIdempotentReplay()).isTrue();
    }

    @Test
    void pemParserLoadsPkcs8PrivateKeyWithEscapedNewlines() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair pair = gen.generateKeyPair();
        String base64 = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String pem = "-----BEGIN PRIVATE KEY-----\\n" + base64 + "\\n-----END PRIVATE KEY-----";

        PrivateKey parsed = PemSslSocketFactoryBuilder.parsePrivateKey(pem);
        assertThat(parsed.getAlgorithm()).isEqualTo("RSA");
        assertThat(parsed.getEncoded()).isEqualTo(pair.getPrivate().getEncoded());
    }

    @Test
    void watchdogRetriesSubscriptionAutomaticallyAfterInitialSubscribeFailure() throws Exception {
        doThrow(new MqttException(MqttException.REASON_CODE_SUBSCRIBE_FAILED))
                .doNothing()
                .when(mqttClient)
                .subscribe(any(String[].class), any(int[].class));

        adapter.connectComplete(false, "ssl://test-ats.iot.ap-southeast-1.amazonaws.com:8883");
        assertThat(adapter.isSubscribed()).isFalse();

        // Simulate watchdog recovery cycle while adapter is running
        adapter.start();
        try {
            long deadline = System.currentTimeMillis() + 3000L;
            while (!adapter.isSubscribed() && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L);
            }
            assertThat(adapter.isSubscribed()).isTrue();
            verify(mqttClient, times(2)).subscribe(any(String[].class), any(int[].class));
        } finally {
            adapter.stop();
        }
    }

    @Test
    void messageArrivedSwallowsExecutorRejectionSoPahoConnectionStaysAlive() {
        ExecutorService rejectingExecutor = mock(ExecutorService.class);
        when(rejectingExecutor.isShutdown()).thenReturn(false);
        when(rejectingExecutor.isTerminated()).thenReturn(false);
        doThrow(new RejectedExecutionException("executor saturated"))
                .when(rejectingExecutor)
                .execute(any(Runnable.class));
        adapter.configureForTest(mqttClient, rejectingExecutor);

        MqttMessage msg = new MqttMessage("{}".getBytes(StandardCharsets.UTF_8));
        assertThatCode(() ->
                        adapter.messageArrived(
                                "chargelocker/v1/up/" + UUID.randomUUID() + "/tap", msg))
                .doesNotThrowAnyException();
        assertThat(adapter.getInboundMessagesReceived()).isEqualTo(1L);
    }

    @Test
    void subscribeDetectsSuback0x80RejectionAndLeavesSubscribedFalse() throws Exception {
        doAnswer(
                        invocation -> {
                            int[] qos = invocation.getArgument(1);
                            qos[0] = 0x80; // AWS IoT Core rejected tap topic subscription
                            qos[1] = 1;
                            qos[2] = 0;
                            return null;
                        })
                .when(mqttClient)
                .subscribe(any(String[].class), any(int[].class));

        adapter.connectComplete(false, "ssl://test-ats.iot.ap-southeast-1.amazonaws.com:8883");

        assertThat(adapter.isSubscribed()).isFalse();
    }

    @Test
    void maskPayloadForLogMasksCardUidHashAndIdempotencyKey() {
        String raw =
                "{\"cardUidHash\":\"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\","
                        + "\"idempotencyKey\":\"tap-in-550e8400-1764856800001\",\"currentEnergyWh\":12.5}";
        String masked = AwsIotMqttDeviceMessagingAdapter.maskPayloadForLog(raw);

        assertThat(masked).contains("\"cardUidHash\":\"e3b0...b855\"");
        assertThat(masked).contains("\"idempotencyKey\":\"tap-...0001\"");
        assertThat(masked).contains("\"currentEnergyWh\":12.5");
        assertThat(masked).doesNotContain("98fc1c149afbf4c8996fb924");
    }

    @Test
    void normalizeBrokerEndpointStripsSchemesSlashesAndWhitespace() {
        assertThat(
                        AwsIotMqttDeviceMessagingAdapter.normalizeBrokerEndpoint(
                                "  ssl://abc-ats.iot.ap-southeast-1.amazonaws.com/  "))
                .isEqualTo("abc-ats.iot.ap-southeast-1.amazonaws.com");
        assertThat(
                        AwsIotMqttDeviceMessagingAdapter.normalizeBrokerEndpoint(
                                "https://abc-ats.iot.ap-southeast-1.amazonaws.com"))
                .isEqualTo("abc-ats.iot.ap-southeast-1.amazonaws.com");
        assertThat(
                        AwsIotMqttDeviceMessagingAdapter.normalizeBrokerEndpoint(
                                "abc-ats.iot.ap-southeast-1.amazonaws.com"))
                .isEqualTo("abc-ats.iot.ap-southeast-1.amazonaws.com");
    }

    private static ExecutorService directExecutor() {
        return new AbstractExecutorService() {
            private volatile boolean shutdown;

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @Override
            public java.util.List<Runnable> shutdownNow() {
                shutdown = true;
                return java.util.List.of();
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
