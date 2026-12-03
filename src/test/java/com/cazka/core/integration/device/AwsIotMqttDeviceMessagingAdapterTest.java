package com.cazka.core.integration.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.AwsIotProperties;
import com.cazka.core.tap.api.dto.HardwareStateEventRequest;
import com.cazka.core.tap.api.dto.TapEventRequest;
import com.cazka.core.tap.api.dto.TelemetryEventRequest;
import com.cazka.core.tap.application.TapOrchestrationService;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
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
import java.util.concurrent.Executors;
import org.eclipse.paho.client.mqttv3.IMqttClient;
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
        tapOrchestrationService = mock(TapOrchestrationService.class);
        ObjectProvider<TapOrchestrationService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(tapOrchestrationService);
        objectMapper = new ObjectMapper();
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-03T16:00:00Z"), ZoneOffset.UTC);

        adapter =
                new AwsIotMqttDeviceMessagingAdapter(
                        new AwsIotProperties(),
                        objectMapper,
                        provider,
                        fixedClock,
                        mqttClient,
                        Executors.newSingleThreadExecutor());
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
    void connectCompleteSubscribesToAllThreeUplinkTopicsWithPrdQos() throws Exception {
        adapter.connectComplete(false, "ssl://test-ats.iot.ap-southeast-1.amazonaws.com:8883");

        ArgumentCaptor<String[]> topicsCaptor = ArgumentCaptor.forClass(String[].class);
        ArgumentCaptor<int[]> qosCaptor = ArgumentCaptor.forClass(int[].class);
        verify(mqttClient).subscribe(topicsCaptor.capture(), qosCaptor.capture());

        assertThat(topicsCaptor.getValue())
                .containsExactly(
                        "chargelocker/v1/up/+/tap",
                        "chargelocker/v1/up/+/hardware-state",
                        "chargelocker/v1/up/+/telemetry");
        assertThat(qosCaptor.getValue()).containsExactly(1, 1, 0);
    }

    @Test
    void handleInboundTapHardwareStateAndTelemetryRouteToOrchestration() {
        UUID deviceId = UUID.randomUUID();

        // MQTT-01 tap with cazka-esp32- prefix in topic
        String tapJson =
                """
                {
                  "cardUidHash": "a".repeat(64),
                  "idempotencyKey": "tap-key-001",
                  "currentEnergyWh": 12.50
                }
                """
                        .replace("\"a\".repeat(64)", "\"" + "a".repeat(64) + "\"");
        adapter.handleInboundMessage(
                "chargelocker/v1/up/cazka-esp32-" + deviceId + "/tap",
                tapJson.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<TapEventRequest> tapCaptor = ArgumentCaptor.forClass(TapEventRequest.class);
        verify(tapOrchestrationService).processTap(tapCaptor.capture());
        assertThat(tapCaptor.getValue().getDeviceId()).isEqualTo(deviceId);
        assertThat(tapCaptor.getValue().getIdempotencyKey()).isEqualTo("tap-key-001");

        // MQTT-02 hardware-state
        String stateJson =
                """
                {
                  "doorState": "CLOSED",
                  "lockState": "LOCKED",
                  "relayState": "ON",
                  "triggerEvent": "DOOR_CLOSED_LOCKED",
                  "initialMeterWh": 100.00
                }
                """;
        adapter.handleInboundMessage(
                "chargelocker/v1/up/" + deviceId + "/hardware-state",
                stateJson.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<HardwareStateEventRequest> stateCaptor =
                ArgumentCaptor.forClass(HardwareStateEventRequest.class);
        verify(tapOrchestrationService).processHardwareState(stateCaptor.capture());
        assertThat(stateCaptor.getValue().getDeviceId()).isEqualTo(deviceId);
        assertThat(stateCaptor.getValue().getRelayState()).isEqualTo("ON");

        // MQTT-03 telemetry
        String telemetryJson =
                """
                {
                  "voltageV": 220.5,
                  "currentA": 1.250,
                  "powerW": 275.63,
                  "energyWh": 105.40
                }
                """;
        adapter.handleInboundMessage(
                "chargelocker/v1/up/" + deviceId + "/telemetry",
                telemetryJson.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<TelemetryEventRequest> telemetryCaptor =
                ArgumentCaptor.forClass(TelemetryEventRequest.class);
        verify(tapOrchestrationService).processTelemetry(telemetryCaptor.capture());
        assertThat(telemetryCaptor.getValue().getDeviceId()).isEqualTo(deviceId);
        assertThat(telemetryCaptor.getValue().getPowerW())
                .isEqualByComparingTo(new BigDecimal("275.63"));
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
}
