package com.cazka.core.integration.device;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.AwsIotProperties;
import com.cazka.core.tap.api.dto.HardwareStateEventRequest;
import com.cazka.core.tap.api.dto.TapEventRequest;
import com.cazka.core.tap.api.dto.TelemetryEventRequest;
import com.cazka.core.tap.application.TapOrchestrationService;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLSocketFactory;
import org.eclipse.paho.client.mqttv3.IMqttClient;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Production AWS IoT Core mTLS MQTT transport adapter for Core Service.
 *
 * <p>Implements CAZKA MQTT Catalog (General &amp; Engineering PRD v1.1 Section 12.4):
 *
 * <ul>
 *   <li>MQTT-01 (Consume, QoS 1): {@code chargelocker/v1/up/{device_id}/tap}
 *   <li>MQTT-02 (Consume, QoS 1): {@code chargelocker/v1/up/{device_id}/hardware-state}
 *   <li>MQTT-03 (Consume, QoS 0): {@code chargelocker/v1/up/{device_id}/telemetry}
 *   <li>MQTT-04 (Produce, QoS 1, retained=false): {@code chargelocker/v1/down/{device_id}/command}
 *   <li>MQTT-05 (Produce, QoS 1, retained=true): {@code chargelocker/v1/down/{device_id}/display}
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "cazka.core.mqtt-transport-mode", havingValue = "aws-iot")
public class AwsIotMqttDeviceMessagingAdapter
        implements DeviceMessagingPort, MqttCallbackExtended, SmartLifecycle {

    private static final Logger log =
            LoggerFactory.getLogger(AwsIotMqttDeviceMessagingAdapter.class);

    static final String TOPIC_PREFIX_UP = "chargelocker/v1/up/";
    static final String TOPIC_PREFIX_DOWN = "chargelocker/v1/down/";
    static final String SUB_TAP = "chargelocker/v1/up/+/tap";
    static final String SUB_HARDWARE_STATE = "chargelocker/v1/up/+/hardware-state";
    static final String SUB_TELEMETRY = "chargelocker/v1/up/+/telemetry";
    private static final String THING_NAME_PREFIX = "cazka-esp32-";

    private final AwsIotProperties awsIotProperties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<TapOrchestrationService> tapOrchestrationProvider;
    private final Clock clock;
    private final ExecutorService inboundExecutor;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile IMqttClient mqttClient;

    @Autowired
    public AwsIotMqttDeviceMessagingAdapter(
            AwsIotProperties awsIotProperties,
            ObjectMapper objectMapper,
            ObjectProvider<TapOrchestrationService> tapOrchestrationProvider,
            Clock clock) {
        this(
                awsIotProperties,
                objectMapper,
                tapOrchestrationProvider,
                clock,
                null,
                Executors.newVirtualThreadPerTaskExecutor());
    }

    AwsIotMqttDeviceMessagingAdapter(
            AwsIotProperties awsIotProperties,
            ObjectMapper objectMapper,
            ObjectProvider<TapOrchestrationService> tapOrchestrationProvider,
            Clock clock,
            IMqttClient preconfiguredClient,
            ExecutorService inboundExecutor) {
        this.awsIotProperties = awsIotProperties;
        this.objectMapper = objectMapper;
        this.tapOrchestrationProvider = tapOrchestrationProvider;
        this.clock = clock;
        this.mqttClient = preconfiguredClient;
        this.inboundExecutor = inboundExecutor;
    }

    // ==================== PRODUCE (MQTT-04 & MQTT-05) ====================

    @Override
    public String publishCommand(
            UUID deviceId, CommandAction action, Map<String, Object> metadata) {
        String commandId = "cmd-" + UUID.randomUUID().toString().substring(0, 8);
        String topic = TOPIC_PREFIX_DOWN + deviceId + "/command";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("commandId", commandId);
        payload.put("deviceId", deviceId.toString());
        payload.put("action", action.name());
        payload.put("timestamp", clock.instant().toString());
        if (metadata != null && !metadata.isEmpty()) {
            payload.put("metadata", metadata);
        }

        publish(topic, payload, 1, false, "MQTT-04");
        log.info(
                "Published MQTT-04 command via AWS IoT Core: commandId={}, topic={}, action={}",
                commandId,
                topic,
                action);
        return commandId;
    }

    @Override
    public void publishDisplay(
            UUID deviceId,
            DisplayScreenType screenType,
            String title,
            String message,
            Map<String, Object> data) {
        String topic = TOPIC_PREFIX_DOWN + deviceId + "/display";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("deviceId", deviceId.toString());
        payload.put("screenType", screenType.name());
        payload.put("title", title);
        payload.put("message", message);
        payload.put("timestamp", clock.instant().toString());
        if (data != null && !data.isEmpty()) {
            payload.put("data", data);
        }

        publish(topic, payload, 1, true, "MQTT-05");
        log.info(
                "Published MQTT-05 display via AWS IoT Core: topic={}, screenType={}, title={}",
                topic,
                screenType,
                title);
    }

    private void publish(
            String topic, Map<String, Object> payload, int qos, boolean retained, String mqttId) {
        IMqttClient client = this.mqttClient;
        if (client == null || !client.isConnected()) {
            log.error("Cannot publish {} to topic={}: MQTT client is not connected", mqttId, topic);
            throw new CoreException(
                    "ERR_MQTT_PUBLISH_FAILED",
                    "Koneksi MQTT ke AWS IoT Core tidak tersedia",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
        try {
            byte[] jsonBytes =
                    objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
            MqttMessage mqttMessage = new MqttMessage(jsonBytes);
            mqttMessage.setQos(qos);
            mqttMessage.setRetained(retained);
            client.publish(topic, mqttMessage);
        } catch (Exception ex) {
            log.error(
                    "Failed to publish {} to topic={}: {}",
                    mqttId,
                    topic,
                    ex.getClass().getSimpleName());
            throw new CoreException(
                    "ERR_MQTT_PUBLISH_FAILED",
                    "Gagal mengirim pesan MQTT ke perangkat",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    // ==================== CONSUME (MQTT-01, MQTT-02, MQTT-03) ====================

    @Override
    public void connectComplete(boolean reconnect, String serverURI) {
        log.info("AWS IoT Core MQTT connected (reconnect={}) to {}", reconnect, serverURI);
        subscribeUplinkTopics();
    }

    @Override
    public void connectionLost(Throwable cause) {
        log.warn(
                "AWS IoT Core MQTT connection lost: {}",
                cause != null ? cause.getMessage() : "unknown");
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        byte[] payloadBytes = message != null ? message.getPayload() : new byte[0];
        inboundExecutor.submit(() -> handleInboundMessage(topic, payloadBytes));
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        // QoS 1 PUBACK received; no application-level ACK required per Core PRD Section 23.
    }

    void handleInboundMessage(String topic, byte[] payloadBytes) {
        String requestId = "mqtt-" + UUID.randomUUID();
        MDC.put("requestId", requestId);
        MDC.put("mqttTopic", topic);
        try {
            ParsedTopic parsed = parseUplinkTopic(topic);
            if (parsed == null) {
                log.warn("Ignoring unrecognized MQTT uplink topic={}", topic);
                return;
            }
            MDC.put("deviceId", parsed.deviceId().toString());
            String json = new String(payloadBytes, StandardCharsets.UTF_8);
            TapOrchestrationService orchestration = tapOrchestrationProvider.getObject();

            switch (parsed.eventType()) {
                case "tap" -> {
                    TapEventRequest req = objectMapper.readValue(json, TapEventRequest.class);
                    if (!matchesTopicDeviceId(parsed.deviceId(), req.getDeviceId(), topic)) {
                        return;
                    }
                    req.setDeviceId(parsed.deviceId());
                    orchestration.processTap(req);
                }
                case "hardware-state" -> {
                    HardwareStateEventRequest req =
                            objectMapper.readValue(json, HardwareStateEventRequest.class);
                    if (!matchesTopicDeviceId(parsed.deviceId(), req.getDeviceId(), topic)) {
                        return;
                    }
                    req.setDeviceId(parsed.deviceId());
                    orchestration.processHardwareState(req);
                }
                case "telemetry" -> {
                    TelemetryEventRequest req =
                            objectMapper.readValue(json, TelemetryEventRequest.class);
                    if (!matchesTopicDeviceId(parsed.deviceId(), req.getDeviceId(), topic)) {
                        return;
                    }
                    req.setDeviceId(parsed.deviceId());
                    orchestration.processTelemetry(req);
                }
                default ->
                        log.warn(
                                "Ignoring unsupported MQTT uplink eventType={} topic={}",
                                parsed.eventType(),
                                topic);
            }
        } catch (Exception ex) {
            log.error(
                    "Failed processing inbound MQTT message on topic={}: {}",
                    topic,
                    ex.getMessage());
        } finally {
            MDC.remove("deviceId");
            MDC.remove("mqttTopic");
            MDC.remove("requestId");
        }
    }

    private boolean matchesTopicDeviceId(UUID topicDeviceId, UUID payloadDeviceId, String topic) {
        if (payloadDeviceId != null && !topicDeviceId.equals(payloadDeviceId)) {
            log.warn(
                    "Rejected MQTT message due to deviceId mismatch: topicDeviceId={} payloadDeviceId={} topic={}",
                    topicDeviceId,
                    payloadDeviceId,
                    topic);
            return false;
        }
        return true;
    }

    static ParsedTopic parseUplinkTopic(String topic) {
        if (topic == null || !topic.startsWith(TOPIC_PREFIX_UP)) {
            return null;
        }
        String remainder = topic.substring(TOPIC_PREFIX_UP.length());
        int slashIdx = remainder.indexOf('/');
        if (slashIdx <= 0 || slashIdx == remainder.length() - 1) {
            return null;
        }
        String rawDeviceSegment = remainder.substring(0, slashIdx);
        String eventType = remainder.substring(slashIdx + 1);
        if (eventType.contains("/")) {
            return null;
        }
        String uuidPart =
                rawDeviceSegment.startsWith(THING_NAME_PREFIX)
                        ? rawDeviceSegment.substring(THING_NAME_PREFIX.length())
                        : rawDeviceSegment;
        try {
            return new ParsedTopic(UUID.fromString(uuidPart), eventType);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private void subscribeUplinkTopics() {
        IMqttClient client = this.mqttClient;
        if (client == null || !client.isConnected()) {
            return;
        }
        try {
            String[] topics = new String[] {SUB_TAP, SUB_HARDWARE_STATE, SUB_TELEMETRY};
            int[] qos = new int[] {1, 1, 0};
            client.subscribe(topics, qos);
            log.info(
                    "Subscribed to AWS IoT Core uplink topics: {}, {}, {}",
                    SUB_TAP,
                    SUB_HARDWARE_STATE,
                    SUB_TELEMETRY);
        } catch (MqttException ex) {
            log.error("Failed to subscribe to AWS IoT Core uplink topics: {}", ex.getMessage());
        }
    }

    // ==================== LIFECYCLE ====================

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        inboundExecutor.submit(this::connectWithRetry);
    }

    private void connectWithRetry() {
        while (running.get()) {
            try {
                connectInternal();
                return;
            } catch (Exception ex) {
                log.error(
                        "Failed to connect to AWS IoT Core MQTT broker {}:{}: {}; retrying in {}ms",
                        awsIotProperties.getBrokerEndpoint(),
                        awsIotProperties.getMqttPort(),
                        ex.getMessage(),
                        awsIotProperties.getConnectionRetryDelayMs());
                try {
                    Thread.sleep(awsIotProperties.getConnectionRetryDelayMs());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void connectInternal() throws Exception {
        String brokerUrl =
                "ssl://"
                        + awsIotProperties.getBrokerEndpoint()
                        + ":"
                        + awsIotProperties.getMqttPort();
        String clientId =
                awsIotProperties.getClientIdPrefix() + UUID.randomUUID().toString().substring(0, 8);

        SSLSocketFactory sslSocketFactory =
                PemSslSocketFactoryBuilder.build(
                        awsIotProperties.getRootCaPem(),
                        awsIotProperties.getCertificatePem(),
                        awsIotProperties.getPrivateKeyPem());

        MqttConnectOptions options = new MqttConnectOptions();
        options.setSocketFactory(sslSocketFactory);
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(awsIotProperties.getConnectTimeoutSeconds());
        options.setKeepAliveInterval(awsIotProperties.getKeepAliveIntervalSeconds());

        IMqttClient client = this.mqttClient;
        if (client == null) {
            client = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            this.mqttClient = client;
        }
        client.setCallback(this);
        client.connect(options);
        subscribeUplinkTopics();
    }

    @Override
    public void stop() {
        running.set(false);
        IMqttClient client = this.mqttClient;
        if (client != null) {
            try {
                if (client.isConnected()) {
                    client.disconnect();
                }
                client.close();
            } catch (MqttException ex) {
                log.warn("Error closing AWS IoT Core MQTT client: {}", ex.getMessage());
            }
            this.mqttClient = null;
        }
        inboundExecutor.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    record ParsedTopic(UUID deviceId, String eventType) {}
}
