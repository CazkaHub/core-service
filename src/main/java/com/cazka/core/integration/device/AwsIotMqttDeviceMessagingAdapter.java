package com.cazka.core.integration.device;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.AwsIotProperties;
import com.cazka.core.tap.api.dto.HardwareStateEventRequest;
import com.cazka.core.tap.api.dto.TapEventOutcomeResponse;
import com.cazka.core.tap.api.dto.TapEventRequest;
import com.cazka.core.tap.api.dto.TelemetryEventRequest;
import com.cazka.core.tap.application.TapOrchestrationService;
import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import javax.net.ssl.SSLSocketFactory;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.IMqttClient;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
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
@Slf4j
@Component
@ConditionalOnProperty(name = "cazka.core.mqtt-transport-mode", havingValue = "aws-iot")
@RequiredArgsConstructor(onConstructor_ = @Autowired)
public class AwsIotMqttDeviceMessagingAdapter
        implements DeviceMessagingPort, MqttCallbackExtended, SmartLifecycle {

    static final String TOPIC_PREFIX_UP = "chargelocker/v1/up/";
    static final String TOPIC_PREFIX_DOWN = "chargelocker/v1/down/";
    static final String SUB_TAP = "chargelocker/v1/up/+/tap";
    static final String SUB_HARDWARE_STATE = "chargelocker/v1/up/+/hardware-state";
    static final String SUB_TELEMETRY = "chargelocker/v1/up/+/telemetry";

    private static final int QOS_AT_MOST_ONCE = 0;
    private static final int QOS_AT_LEAST_ONCE = 1;
    private static final String THING_NAME_PREFIX = "cazka-esp32-";

    private final AwsIotProperties awsIotProperties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<TapOrchestrationService> tapOrchestrationProvider;
    private final Validator validator;
    private final Clock clock;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean subscribedForCurrentSession = new AtomicBoolean(false);

    private volatile IMqttClient mqttClient;
    private volatile boolean preconfiguredClient;
    private volatile ExecutorService inboundExecutor = Executors.newVirtualThreadPerTaskExecutor();

    void configureForTest(IMqttClient client, ExecutorService executor) {
        this.mqttClient = client;
        this.preconfiguredClient = client != null;
        if (executor != null) {
            this.inboundExecutor = executor;
        }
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

        long durationMs = publish(deviceId, topic, payload, QOS_AT_LEAST_ONCE, false, "MQTT-04");
        log.info(
                "Published MQTT-04 command via AWS IoT Core: commandId={}, deviceId={}, topic={}, action={}, qos={}, retained={}, durationMs={}",
                commandId,
                deviceId,
                topic,
                action,
                QOS_AT_LEAST_ONCE,
                false,
                durationMs);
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

        long durationMs = publish(deviceId, topic, payload, QOS_AT_LEAST_ONCE, true, "MQTT-05");
        log.info(
                "Published MQTT-05 display via AWS IoT Core: deviceId={}, topic={}, screenType={}, title={}, qos={}, retained={}, durationMs={}",
                deviceId,
                topic,
                screenType,
                title,
                QOS_AT_LEAST_ONCE,
                true,
                durationMs);
    }

    private long publish(
            UUID deviceId,
            String topic,
            Map<String, Object> payload,
            int qos,
            boolean retained,
            String mqttId) {
        String previousDeviceId = MDC.get("deviceId");
        String previousTopic = MDC.get("mqttTopic");
        MDC.put("deviceId", deviceId.toString());
        MDC.put("mqttTopic", topic);
        long startNanos = System.nanoTime();
        try {
            IMqttClient client = this.mqttClient;
            if (client == null || !client.isConnected()) {
                log.error(
                        "Cannot publish {} to topic={}: AWS IoT Core MQTT client is not connected (deviceId={})",
                        mqttId,
                        topic,
                        deviceId);
                throw new CoreException(
                        "ERR_MQTT_PUBLISH_FAILED",
                        "Koneksi MQTT ke AWS IoT Core tidak tersedia",
                        HttpStatus.SERVICE_UNAVAILABLE);
            }

            byte[] jsonBytes =
                    objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
            MqttMessage mqttMessage = new MqttMessage(jsonBytes);
            mqttMessage.setQos(qos);
            mqttMessage.setRetained(retained);
            client.publish(topic, mqttMessage);
            return elapsedMs(startNanos);
        } catch (CoreException ex) {
            throw ex;
        } catch (MqttException ex) {
            log.error(
                    "Failed to publish {} via AWS IoT Core: deviceId={}, topic={}, qos={}, retained={}, reasonCode={}, error={}, durationMs={}",
                    mqttId,
                    deviceId,
                    topic,
                    qos,
                    retained,
                    ex.getReasonCode(),
                    ex.getMessage(),
                    elapsedMs(startNanos));
            throw new CoreException(
                    "ERR_MQTT_PUBLISH_FAILED",
                    "Gagal mengirim pesan MQTT ke perangkat",
                    HttpStatus.SERVICE_UNAVAILABLE);
        } catch (Exception ex) {
            log.error(
                    "Failed to publish {} via AWS IoT Core: deviceId={}, topic={}, errorType={}, error={}, durationMs={}",
                    mqttId,
                    deviceId,
                    topic,
                    ex.getClass().getSimpleName(),
                    ex.getMessage(),
                    elapsedMs(startNanos));
            throw new CoreException(
                    "ERR_MQTT_PUBLISH_FAILED",
                    "Gagal mengirim pesan MQTT ke perangkat",
                    HttpStatus.SERVICE_UNAVAILABLE);
        } finally {
            restoreMdc("deviceId", previousDeviceId);
            restoreMdc("mqttTopic", previousTopic);
        }
    }

    // ==================== CONSUME (MQTT-01, MQTT-02, MQTT-03) ====================

    @Override
    public void connectComplete(boolean reconnect, String serverURI) {
        IMqttClient client = this.mqttClient;
        String clientId = client != null ? client.getClientId() : "unknown";
        log.info(
                "AWS IoT Core MQTT connected: reconnect={}, serverURI={}, clientId={}",
                reconnect,
                serverURI,
                clientId);
        if (reconnect) {
            subscribedForCurrentSession.set(false);
        }
        subscribeUplinkTopics();
    }

    @Override
    public void connectionLost(Throwable cause) {
        subscribedForCurrentSession.set(false);
        if (cause instanceof MqttException mqttEx) {
            log.warn(
                    "AWS IoT Core MQTT connection lost: reasonCode={}, message={} (automatic reconnect enabled)",
                    mqttEx.getReasonCode(),
                    mqttEx.getMessage());
        } else {
            log.warn(
                    "AWS IoT Core MQTT connection lost: {} (automatic reconnect enabled)",
                    cause != null ? cause.getMessage() : "unknown");
        }
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        byte[] payloadBytes =
                message != null && message.getPayload() != null
                        ? message.getPayload().clone()
                        : new byte[0];
        int qos = message != null ? message.getQos() : QOS_AT_MOST_ONCE;
        boolean retained = message != null && message.isRetained();
        boolean duplicate = message != null && message.isDuplicate();

        log.debug(
                "Inbound AWS IoT Core MQTT frame queued: topic={}, qos={}, retained={}, duplicate={}, payloadBytes={}",
                topic,
                qos,
                retained,
                duplicate,
                payloadBytes.length);
        inboundExecutor.submit(
                () -> handleInboundMessage(topic, payloadBytes, qos, retained, duplicate));
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        // QoS 1 PUBACK confirms broker delivery only; never actuator execution per Core PRD.
        if (token != null && log.isDebugEnabled()) {
            log.debug(
                    "AWS IoT Core MQTT QoS delivery acknowledged by broker: messageId={}, topics={}",
                    token.getMessageId(),
                    Arrays.toString(token.getTopics()));
        }
    }

    void handleInboundMessage(String topic, byte[] payloadBytes) {
        handleInboundMessage(topic, payloadBytes, QOS_AT_LEAST_ONCE, false, false);
    }

    void handleInboundMessage(
            String topic, byte[] payloadBytes, int qos, boolean retained, boolean duplicate) {
        long startNanos = System.nanoTime();
        String requestId = "mqtt-" + UUID.randomUUID();
        MDC.put("requestId", requestId);
        MDC.put("mqttTopic", topic);
        try {
            ParsedTopic parsed = parseUplinkTopic(topic);
            if (parsed == null) {
                log.warn(
                        "Ignoring unrecognized MQTT uplink topic={}, qos={}, payloadBytes={}",
                        topic,
                        qos,
                        payloadBytes.length);
                return;
            }
            UUID deviceId = parsed.getDeviceId();
            String eventType = parsed.getEventType();
            MDC.put("deviceId", deviceId.toString());
            MDC.put("operation", "mqtt." + eventType);

            log.info(
                    "Received MQTT uplink event: eventType={}, deviceId={}, topic={}, qos={}, retained={}, duplicate={}, payloadBytes={}",
                    eventType,
                    deviceId,
                    topic,
                    qos,
                    retained,
                    duplicate,
                    payloadBytes.length);

            String json = new String(payloadBytes, StandardCharsets.UTF_8);
            TapOrchestrationService orchestration = tapOrchestrationProvider.getObject();

            switch (eventType) {
                case "tap" -> processTapMessage(topic, deviceId, json, orchestration, startNanos);
                case "hardware-state" ->
                        processHardwareStateMessage(
                                topic, deviceId, json, retained, orchestration, startNanos);
                case "telemetry" ->
                        processTelemetryMessage(topic, deviceId, json, orchestration, startNanos);
                default ->
                        log.warn(
                                "Ignoring unsupported MQTT uplink eventType={}, deviceId={}, topic={}",
                                eventType,
                                deviceId,
                                topic);
            }
        } catch (CoreException ex) {
            MDC.put("errorCode", ex.getErrorCode());
            MDC.put("outcome", "error");
            MDC.put("durationMs", String.valueOf(elapsedMs(startNanos)));
            log.warn(
                    "Inbound MQTT message processing failed with business/integration error: topic={}, errorCode={}, status={}, message={}, durationMs={}",
                    topic,
                    ex.getErrorCode(),
                    ex.getHttpStatus().value(),
                    ex.getMessage(),
                    elapsedMs(startNanos));
        } catch (Exception ex) {
            MDC.put("outcome", "error");
            MDC.put("durationMs", String.valueOf(elapsedMs(startNanos)));
            log.error(
                    "Unexpected failure processing inbound MQTT message: topic={}, errorType={}, message={}, durationMs={}",
                    topic,
                    ex.getClass().getSimpleName(),
                    ex.getMessage(),
                    elapsedMs(startNanos),
                    ex);
        } finally {
            MDC.remove("durationMs");
            MDC.remove("outcome");
            MDC.remove("errorCode");
            MDC.remove("operation");
            MDC.remove("deviceId");
            MDC.remove("mqttTopic");
            MDC.remove("requestId");
        }
    }

    private void processTapMessage(
            String topic,
            UUID deviceId,
            String json,
            TapOrchestrationService orchestration,
            long startNanos) {
        TapEventRequest req = objectMapper.readValue(json, TapEventRequest.class);
        if (!matchesTopicDeviceId(deviceId, req.getDeviceId(), topic)) {
            return;
        }
        req.setDeviceId(deviceId);
        if (!isValidPayload(req, "MQTT-01", topic, deviceId)) {
            return;
        }
        TapEventOutcomeResponse outcome = orchestration.processTap(req);
        long durationMs = elapsedMs(startNanos);
        MDC.put("durationMs", String.valueOf(durationMs));
        MDC.put("outcome", outcome.isAccepted() ? "success" : "rejected");
        if (outcome.getSessionId() != null) {
            MDC.put("sessionId", outcome.getSessionId().toString());
        }
        try {
            log.info(
                    "Completed MQTT-01 tap processing: deviceId={}, tapType={}, accepted={}, duplicate={}, resultCode={}, sessionId={}, commandId={}, durationMs={}",
                    deviceId,
                    outcome.getTapType(),
                    outcome.isAccepted(),
                    outcome.isDuplicate(),
                    outcome.getResultCode(),
                    outcome.getSessionId(),
                    outcome.getCommandId(),
                    durationMs);
        } finally {
            MDC.remove("sessionId");
        }
    }

    private void processHardwareStateMessage(
            String topic,
            UUID deviceId,
            String json,
            boolean retained,
            TapOrchestrationService orchestration,
            long startNanos) {
        HardwareStateEventRequest req =
                objectMapper.readValue(json, HardwareStateEventRequest.class);
        if (!matchesTopicDeviceId(deviceId, req.getDeviceId(), topic)) {
            return;
        }
        req.setDeviceId(deviceId);
        if (!isValidPayload(req, "MQTT-02", topic, deviceId)) {
            return;
        }
        orchestration.processHardwareState(req);
        long durationMs = elapsedMs(startNanos);
        MDC.put("durationMs", String.valueOf(durationMs));
        MDC.put("outcome", "success");
        log.info(
                "Completed MQTT-02 hardware-state processing: deviceId={}, doorState={}, lockState={}, relayState={}, triggerEvent={}, retained={}, durationMs={}",
                deviceId,
                req.getDoorState(),
                req.getLockState(),
                req.getRelayState(),
                req.getTriggerEvent(),
                retained,
                durationMs);
    }

    private void processTelemetryMessage(
            String topic,
            UUID deviceId,
            String json,
            TapOrchestrationService orchestration,
            long startNanos) {
        TelemetryEventRequest req = objectMapper.readValue(json, TelemetryEventRequest.class);
        if (!matchesTopicDeviceId(deviceId, req.getDeviceId(), topic)) {
            return;
        }
        req.setDeviceId(deviceId);
        if (!isValidPayload(req, "MQTT-03", topic, deviceId)) {
            return;
        }
        orchestration.processTelemetry(req);
        long durationMs = elapsedMs(startNanos);
        MDC.put("durationMs", String.valueOf(durationMs));
        MDC.put("outcome", "success");
        log.info(
                "Completed MQTT-03 telemetry processing: deviceId={}, sessionId={}, powerW={}, energyWh={}, readingType={}, durationMs={}",
                deviceId,
                req.getSessionId(),
                req.getPowerW(),
                req.getEnergyWh(),
                req.getReadingType() != null ? req.getReadingType() : "PERIODIC",
                durationMs);
    }

    private <T> boolean isValidPayload(T payload, String mqttId, String topic, UUID deviceId) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (violations.isEmpty()) {
            return true;
        }
        String summary =
                violations.stream()
                        .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                        .sorted()
                        .collect(Collectors.joining(", "));
        MDC.put("errorCode", "ERR_VALIDATION");
        MDC.put("outcome", "validation_error");
        log.warn(
                "Rejected malformed {} payload: deviceId={}, topic={}, violations=[{}]",
                mqttId,
                deviceId,
                topic,
                summary);
        return false;
    }

    private boolean matchesTopicDeviceId(UUID topicDeviceId, UUID payloadDeviceId, String topic) {
        if (payloadDeviceId != null && !topicDeviceId.equals(payloadDeviceId)) {
            MDC.put("errorCode", "ERR_DEVICE_ID_MISMATCH");
            MDC.put("outcome", "rejected");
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
        if (!subscribedForCurrentSession.compareAndSet(false, true)) {
            return;
        }
        try {
            String[] topics = new String[] {SUB_TAP, SUB_HARDWARE_STATE, SUB_TELEMETRY};
            int[] qos = new int[] {QOS_AT_LEAST_ONCE, QOS_AT_LEAST_ONCE, QOS_AT_MOST_ONCE};
            client.subscribe(topics, qos);
            log.info(
                    "Subscribed to AWS IoT Core uplink topics: {} (QoS {}), {} (QoS {}), {} (QoS {})",
                    SUB_TAP,
                    QOS_AT_LEAST_ONCE,
                    SUB_HARDWARE_STATE,
                    QOS_AT_LEAST_ONCE,
                    SUB_TELEMETRY,
                    QOS_AT_MOST_ONCE);
        } catch (MqttException ex) {
            subscribedForCurrentSession.set(false);
            log.error(
                    "Failed to subscribe to AWS IoT Core uplink topics: reasonCode={}, error={}",
                    ex.getReasonCode(),
                    ex.getMessage());
        }
    }

    // ==================== LIFECYCLE ====================

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        if (inboundExecutor.isShutdown() || inboundExecutor.isTerminated()) {
            inboundExecutor = Executors.newVirtualThreadPerTaskExecutor();
        }
        log.info(
                "Starting AWS IoT Core MQTT adapter: endpoint={}:{}, region={}, clientIdPrefix={}",
                awsIotProperties.getBrokerEndpoint(),
                awsIotProperties.getMqttPort(),
                awsIotProperties.getRegion(),
                awsIotProperties.getClientIdPrefix());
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
        options.setMaxInflight(awsIotProperties.getMaxInflight());

        IMqttClient client = this.mqttClient;
        boolean createdNewClient = false;
        if (client == null) {
            MqttClient pahoClient = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            pahoClient.setTimeToWait(awsIotProperties.getPublishTimeoutMs());
            client = pahoClient;
            createdNewClient = true;
        }

        subscribedForCurrentSession.set(false);
        client.setCallback(this);
        this.mqttClient = client;
        try {
            log.info(
                    "Connecting to AWS IoT Core MQTT broker: url={}, clientId={}, keepAliveSec={}, maxInflight={}",
                    brokerUrl,
                    clientId,
                    awsIotProperties.getKeepAliveIntervalSeconds(),
                    awsIotProperties.getMaxInflight());
            client.connect(options);
            // Safety fallback in case the underlying IMqttClient did not invoke connectComplete.
            subscribeUplinkTopics();
        } catch (Exception ex) {
            if (createdNewClient && !preconfiguredClient) {
                this.mqttClient = null;
                closeClientQuietly(client);
            }
            throw ex;
        }
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        subscribedForCurrentSession.set(false);
        log.info("Stopping AWS IoT Core MQTT adapter");
        IMqttClient client = this.mqttClient;
        if (client != null) {
            closeClientQuietly(client);
            this.mqttClient = null;
            this.preconfiguredClient = false;
        }
        inboundExecutor.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    private void closeClientQuietly(IMqttClient client) {
        try {
            if (client.isConnected()) {
                client.disconnect();
            }
            client.close();
        } catch (MqttException ex) {
            log.warn(
                    "Error closing AWS IoT Core MQTT client: reasonCode={}, error={}",
                    ex.getReasonCode(),
                    ex.getMessage());
        }
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static void restoreMdc(String key, String previousValue) {
        if (previousValue == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previousValue);
        }
    }

    @Getter
    @AllArgsConstructor
    static final class ParsedTopic {

        private final UUID deviceId;
        private final String eventType;
    }
}
