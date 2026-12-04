package com.cazka.core.integration.device;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.common.logging.SensitiveDataMasker;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
@ConditionalOnProperty(
        name = "cazka.core.mqtt-enabled",
        havingValue = "true",
        matchIfMissing = true)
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
    private static final int SUBACK_FAILURE_CODE = 0x80;
    private static final int MAX_LOGGED_PAYLOAD_CHARS = 2048;
    private static final String THING_NAME_PREFIX = "cazka-esp32-";
    private static final Pattern SENSITIVE_JSON_FIELD_PATTERN =
            Pattern.compile("(\"(?:cardUidHash|idempotencyKey)\"\\s*:\\s*\")([^\"]*)(\")");

    private final AwsIotProperties awsIotProperties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<TapOrchestrationService> tapOrchestrationProvider;
    private final Validator validator;
    private final Clock clock;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean subscribedForCurrentSession = new AtomicBoolean(false);
    private final AtomicLong inboundMessagesReceived = new AtomicLong(0);
    private final AtomicLong disconnectedSinceNanos = new AtomicLong(0);
    private final AtomicLong lastHeartbeatLogNanos = new AtomicLong(0);
    private final Object connectionLock = new Object();
    private final Object subscriptionLock = new Object();

    private volatile IMqttClient mqttClient;
    private volatile boolean preconfiguredClient;
    private volatile ExecutorService inboundExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private volatile ScheduledExecutorService watchdogScheduler;

    void configureForTest(IMqttClient client, ExecutorService executor) {
        this.mqttClient = client;
        this.preconfiguredClient = client != null;
        if (executor != null) {
            this.inboundExecutor = executor;
        }
    }

    public boolean isConnected() {
        IMqttClient client = this.mqttClient;
        return client != null && client.isConnected();
    }

    public boolean isSubscribed() {
        return subscribedForCurrentSession.get();
    }

    public long getInboundMessagesReceived() {
        return inboundMessagesReceived.get();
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
                "Published MQTT-04 command via AWS IoT Core: commandId={}, deviceId={}, topic={}, action={}, qos={}, retained={}, durationMs={}, payload={}",
                commandId,
                deviceId,
                topic,
                action,
                QOS_AT_LEAST_ONCE,
                false,
                durationMs,
                payload);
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
                "Published MQTT-05 display via AWS IoT Core: deviceId={}, topic={}, screenType={}, title={}, qos={}, retained={}, durationMs={}, payload={}",
                deviceId,
                topic,
                screenType,
                title,
                QOS_AT_LEAST_ONCE,
                true,
                durationMs,
                payload);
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
        try {
            IMqttClient client = this.mqttClient;
            String clientId = client != null ? client.getClientId() : "unknown";
            disconnectedSinceNanos.set(0L);
            log.info(
                    "AWS IoT Core MQTT connected: reconnect={}, serverURI={}, clientId={}",
                    reconnect,
                    serverURI,
                    clientId);
            if (reconnect) {
                subscribedForCurrentSession.set(false);
            }
            // Offload blocking subscribe off Paho's callback thread to avoid CommsCallback
            // deadlock.
            getOrCreateInboundExecutor().submit(this::subscribeUplinkTopics);
        } catch (Throwable ex) {
            log.error(
                    "Failed to schedule uplink topic subscription on connectComplete: {}",
                    ex.getMessage(),
                    ex);
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        subscribedForCurrentSession.set(false);
        disconnectedSinceNanos.compareAndSet(0L, System.nanoTime());
        if (cause instanceof MqttException mqttEx) {
            Throwable root = mqttEx.getCause();
            log.warn(
                    "AWS IoT Core MQTT connection lost: reasonCode={}, message={}, cause={} (automatic reconnect and watchdog recovery active)",
                    mqttEx.getReasonCode(),
                    mqttEx.getMessage(),
                    root != null
                            ? root.getClass().getSimpleName() + ": " + root.getMessage()
                            : "none");
        } else {
            log.warn(
                    "AWS IoT Core MQTT connection lost: {} (automatic reconnect and watchdog recovery active)",
                    cause != null
                            ? cause.getClass().getSimpleName() + ": " + cause.getMessage()
                            : "unknown");
        }
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        try {
            byte[] payloadBytes =
                    message != null && message.getPayload() != null
                            ? message.getPayload().clone()
                            : new byte[0];
            int qos = message != null ? message.getQos() : QOS_AT_MOST_ONCE;
            boolean retained = message != null && message.isRetained();
            boolean duplicate = message != null && message.isDuplicate();
            long count = inboundMessagesReceived.incrementAndGet();

            log.info(
                    "MQTT message arrived from AWS IoT Core: topic={}, qos={}, retained={}, duplicate={}, payloadBytes={}, messageCount={}",
                    topic,
                    qos,
                    retained,
                    duplicate,
                    payloadBytes.length,
                    count);
            getOrCreateInboundExecutor()
                    .execute(() ->
                            handleInboundMessage(topic, payloadBytes, qos, retained, duplicate));
        } catch (Throwable ex) {
            // Never propagate exceptions to Paho's CommsCallback thread, which would terminate the
            // connection.
            log.error(
                    "Failed to enqueue inbound AWS IoT Core MQTT message for topic={}: {}",
                    topic,
                    ex.getMessage(),
                    ex);
        }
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
        String json = new String(payloadBytes, StandardCharsets.UTF_8);
        String maskedPayload = maskPayloadForLog(json);
        try {
            ParsedTopic parsed = parseUplinkTopic(topic);
            if (parsed == null) {
                log.warn(
                        "Ignoring unrecognized MQTT uplink topic={}, qos={}, payloadBytes={}, expectedPattern=chargelocker/v1/up/{{uuid|cazka-esp32-uuid}}/{{tap|hardware-state|telemetry}}, payload={}",
                        topic,
                        qos,
                        payloadBytes.length,
                        maskedPayload);
                return;
            }
            UUID deviceId = parsed.getDeviceId();
            String eventType = parsed.getEventType();
            MDC.put("deviceId", deviceId.toString());
            MDC.put("operation", "mqtt." + eventType);

            log.info(
                    "Consuming MQTT uplink message: eventType={}, deviceId={}, topic={}, qos={}, retained={}, duplicate={}, payloadBytes={}, payload={}",
                    eventType,
                    deviceId,
                    topic,
                    qos,
                    retained,
                    duplicate,
                    payloadBytes.length,
                    maskedPayload);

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
                                "Ignoring unsupported MQTT uplink eventType={}, deviceId={}, topic={}, payload={}",
                                eventType,
                                deviceId,
                                topic,
                                maskedPayload);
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
        } catch (Throwable ex) {
            MDC.put("outcome", "error");
            MDC.put("durationMs", String.valueOf(elapsedMs(startNanos)));
            log.error(
                    "Unexpected failure processing inbound MQTT message: topic={}, errorType={}, message={}, payload={}, durationMs={}",
                    topic,
                    ex.getClass().getSimpleName(),
                    ex.getMessage(),
                    maskedPayload,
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

    void subscribeUplinkTopics() {
        synchronized (subscriptionLock) {
            IMqttClient client = this.mqttClient;
            if (client == null || !client.isConnected()) {
                return;
            }
            if (subscribedForCurrentSession.get()) {
                return;
            }
            try {
                String[] topics = new String[] {SUB_TAP, SUB_HARDWARE_STATE, SUB_TELEMETRY};
                int[] qos = new int[] {QOS_AT_LEAST_ONCE, QOS_AT_LEAST_ONCE, QOS_AT_MOST_ONCE};
                client.subscribe(topics, qos);
                // Paho mutates the qos array in place with broker SUBACK granted QoS and does NOT
                // throw when multiple topics are subscribed and one or more return 0x80 (128).
                List<String> rejectedTopics = new ArrayList<>();
                for (int i = 0; i < topics.length; i++) {
                    if (qos[i] == SUBACK_FAILURE_CODE) {
                        rejectedTopics.add(topics[i]);
                    }
                }
                if (!rejectedTopics.isEmpty()) {
                    subscribedForCurrentSession.set(false);
                    log.error(
                            "AWS IoT Core REJECTED MQTT subscription (SUBACK 0x80/128) for topics={}: clientId={}, grantedQos=[{}={}, {}={}, {}={}] — verify AWS IoT Policy allows iot:Subscribe and iot:Receive on these topic filters",
                            rejectedTopics,
                            client.getClientId(),
                            SUB_TAP,
                            qos[0],
                            SUB_HARDWARE_STATE,
                            qos[1],
                            SUB_TELEMETRY,
                            qos[2]);
                    return;
                }
                subscribedForCurrentSession.set(true);
                lastHeartbeatLogNanos.set(System.nanoTime());
                log.info(
                        "AWS IoT Core MQTT listener subscribed and actively listening: clientId={}, topics=[{} (grantedQoS={}), {} (grantedQoS={}), {} (grantedQoS={})]",
                        client.getClientId(),
                        SUB_TAP,
                        qos[0],
                        SUB_HARDWARE_STATE,
                        qos[1],
                        SUB_TELEMETRY,
                        qos[2]);
            } catch (MqttException ex) {
                subscribedForCurrentSession.set(false);
                Throwable root = ex.getCause();
                log.error(
                        "Failed to subscribe to AWS IoT Core uplink topics: clientId={}, reasonCode={}, error={}, cause={}",
                        client.getClientId(),
                        ex.getReasonCode(),
                        ex.getMessage(),
                        root != null
                                ? root.getClass().getSimpleName() + ": " + root.getMessage()
                                : "none");
            } catch (Exception ex) {
                subscribedForCurrentSession.set(false);
                log.error(
                        "Unexpected error subscribing to AWS IoT Core uplink topics: clientId={}, errorType={}, error={}",
                        client.getClientId(),
                        ex.getClass().getSimpleName(),
                        ex.getMessage(),
                        ex);
            }
        }
    }

    // ==================== LIFECYCLE ====================

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        getOrCreateInboundExecutor();
        watchdogScheduler =
                Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "aws-iot-mqtt-watchdog");
                    thread.setDaemon(true);
                    return thread;
                });
        log.info(
                "Starting AWS IoT Core MQTT listener: endpoint={}:{}, region={}, clientIdPrefix={}, rootCaConfigured={}, certConfigured={}, keyConfigured={}, uplinkTopics=[{}, {}, {}]",
                normalizeBrokerEndpoint(awsIotProperties.getBrokerEndpoint()),
                awsIotProperties.getMqttPort(),
                awsIotProperties.getRegion(),
                awsIotProperties.getClientIdPrefix(),
                isNotBlank(awsIotProperties.getRootCaPem()),
                isNotBlank(awsIotProperties.getCertificatePem()),
                isNotBlank(awsIotProperties.getPrivateKeyPem()),
                SUB_TAP,
                SUB_HARDWARE_STATE,
                SUB_TELEMETRY);
        scheduleWatchdog(0L);
    }

    private void scheduleWatchdog(long delayMs) {
        ScheduledExecutorService scheduler = this.watchdogScheduler;
        if (!running.get() || scheduler == null || scheduler.isShutdown()) {
            return;
        }
        scheduler.schedule(this::runWatchdogCycle, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
    }

    private void runWatchdogCycle() {
        if (!running.get()) {
            return;
        }
        boolean healthy = false;
        try {
            healthy = ensureListening();
        } catch (Throwable ex) {
            log.error(
                    "Unexpected error in AWS IoT Core MQTT listener watchdog: errorType={}, error={}",
                    ex.getClass().getSimpleName(),
                    ex.getMessage(),
                    ex);
        }
        if (running.get()) {
            long nextDelayMs =
                    healthy
                            ? Math.max(1000L, awsIotProperties.getHealthCheckIntervalMs())
                            : Math.max(250L, awsIotProperties.getConnectionRetryDelayMs());
            scheduleWatchdog(nextDelayMs);
        }
    }

    boolean ensureListening() {
        synchronized (connectionLock) {
            if (!running.get()) {
                return false;
            }
            IMqttClient client = this.mqttClient;
            if (client == null) {
                try {
                    connectInternal();
                } catch (Exception ex) {
                    logConnectFailure(ex);
                    return false;
                }
                return isConnected() && isSubscribed();
            }

            if (!client.isConnected()) {
                long now = System.nanoTime();
                disconnectedSinceNanos.compareAndSet(0L, now);
                long downMs = (now - disconnectedSinceNanos.get()) / 1_000_000L;
                if (preconfiguredClient) {
                    log.warn(
                            "AWS IoT Core MQTT preconfigured client is disconnected ({}ms); waiting for reconnect",
                            downMs);
                    return false;
                }
                if (downMs >= awsIotProperties.getConnectionRetryDelayMs()) {
                    log.warn(
                            "AWS IoT Core MQTT client remained disconnected for {}ms; forcing clean reconnect to {}:{}",
                            downMs,
                            normalizeBrokerEndpoint(awsIotProperties.getBrokerEndpoint()),
                            awsIotProperties.getMqttPort());
                    this.mqttClient = null;
                    subscribedForCurrentSession.set(false);
                    closeClientQuietly(client);
                    try {
                        connectInternal();
                    } catch (Exception ex) {
                        logConnectFailure(ex);
                        return false;
                    }
                    return isConnected() && isSubscribed();
                }
                log.info(
                        "AWS IoT Core MQTT client is disconnected ({}ms); waiting for automatic reconnect",
                        downMs);
                return false;
            }

            disconnectedSinceNanos.set(0L);
            if (!subscribedForCurrentSession.get()) {
                log.warn(
                        "AWS IoT Core MQTT client is connected (clientId={}) but uplink topics are not subscribed; subscribing now",
                        client.getClientId());
                subscribeUplinkTopics();
                return isConnected() && isSubscribed();
            }

            long heartbeatIntervalMs = awsIotProperties.getListenerHeartbeatLogIntervalMs();
            long lastLog = lastHeartbeatLogNanos.get();
            if (heartbeatIntervalMs > 0
                    && (lastLog == 0L || elapsedMs(lastLog) >= heartbeatIntervalMs)) {
                lastHeartbeatLogNanos.set(System.nanoTime());
                log.info(
                        "AWS IoT Core MQTT listener active: status=LISTENING, connected=true, subscribed=true, clientId={}, broker={}:{}, topics=[{}, {}, {}], inboundMessagesReceived={}",
                        client.getClientId(),
                        normalizeBrokerEndpoint(awsIotProperties.getBrokerEndpoint()),
                        awsIotProperties.getMqttPort(),
                        SUB_TAP,
                        SUB_HARDWARE_STATE,
                        SUB_TELEMETRY,
                        inboundMessagesReceived.get());
            }
            return true;
        }
    }

    private void logConnectFailure(Exception ex) {
        String endpoint = normalizeBrokerEndpoint(awsIotProperties.getBrokerEndpoint());
        Throwable root = ex.getCause();
        if (ex instanceof MqttException mqttEx) {
            log.error(
                    "Failed to connect to AWS IoT Core MQTT broker {}:{}: reasonCode={}, error={}, cause={}; retrying in {}ms",
                    endpoint,
                    awsIotProperties.getMqttPort(),
                    mqttEx.getReasonCode(),
                    mqttEx.getMessage(),
                    root != null
                            ? root.getClass().getSimpleName() + ": " + root.getMessage()
                            : "none",
                    awsIotProperties.getConnectionRetryDelayMs());
        } else {
            log.error(
                    "Failed to connect to AWS IoT Core MQTT broker {}:{}: errorType={}, error={}, cause={}; retrying in {}ms",
                    endpoint,
                    awsIotProperties.getMqttPort(),
                    ex.getClass().getSimpleName(),
                    ex.getMessage(),
                    root != null
                            ? root.getClass().getSimpleName() + ": " + root.getMessage()
                            : "none",
                    awsIotProperties.getConnectionRetryDelayMs());
        }
    }

    private void connectInternal() throws Exception {
        String endpoint = normalizeBrokerEndpoint(awsIotProperties.getBrokerEndpoint());
        String brokerUrl = "ssl://" + endpoint + ":" + awsIotProperties.getMqttPort();
        String clientId =
                awsIotProperties.getClientIdPrefix() + UUID.randomUUID().toString().substring(0, 8);

        SSLSocketFactory sslSocketFactory =
                PemSslSocketFactoryBuilder.build(
                        awsIotProperties.getRootCaPem(),
                        awsIotProperties.getCertificatePem(),
                        awsIotProperties.getPrivateKeyPem());

        MqttConnectOptions options = new MqttConnectOptions();
        options.setSocketFactory(sslSocketFactory);
        options.setMqttVersion(MqttConnectOptions.MQTT_VERSION_3_1_1);
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(awsIotProperties.getConnectTimeoutSeconds());
        options.setKeepAliveInterval(awsIotProperties.getKeepAliveIntervalSeconds());
        options.setMaxInflight(awsIotProperties.getMaxInflight());

        IMqttClient client = this.mqttClient;
        boolean createdNewClient = false;
        if (client == null) {
            MqttClient pahoClient = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            long timeToWaitMs =
                    Math.max(
                            awsIotProperties.getPublishTimeoutMs(),
                            awsIotProperties.getConnectTimeoutSeconds() * 1000L);
            pahoClient.setTimeToWait(timeToWaitMs);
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
            disconnectedSinceNanos.set(0L);
            // Subscribe immediately after connect returns (synchronized with connectComplete
            // fallback).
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
        disconnectedSinceNanos.set(0L);
        log.info("Stopping AWS IoT Core MQTT listener");
        ScheduledExecutorService scheduler = this.watchdogScheduler;
        if (scheduler != null) {
            scheduler.shutdownNow();
            this.watchdogScheduler = null;
        }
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

    private ExecutorService getOrCreateInboundExecutor() {
        ExecutorService executor = this.inboundExecutor;
        if (executor == null || executor.isShutdown() || executor.isTerminated()) {
            executor = Executors.newVirtualThreadPerTaskExecutor();
            this.inboundExecutor = executor;
        }
        return executor;
    }

    static String normalizeBrokerEndpoint(String rawEndpoint) {
        if (rawEndpoint == null) {
            return "";
        }
        String normalized = rawEndpoint.trim();
        if (normalized.startsWith("ssl://")) {
            normalized = normalized.substring("ssl://".length());
        } else if (normalized.startsWith("tls://")) {
            normalized = normalized.substring("tls://".length());
        } else if (normalized.startsWith("https://")) {
            normalized = normalized.substring("https://".length());
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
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

    static String maskPayloadForLog(String rawPayload) {
        if (rawPayload == null) {
            return "";
        }
        String singleLine = rawPayload.replace('\r', ' ').replace('\n', ' ').trim();
        Matcher matcher = SENSITIVE_JSON_FIELD_PATTERN.matcher(singleLine);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String masked = SensitiveDataMasker.mask(matcher.group(2));
            matcher.appendReplacement(
                    sb, Matcher.quoteReplacement(matcher.group(1) + masked + matcher.group(3)));
        }
        matcher.appendTail(sb);
        if (sb.length() > MAX_LOGGED_PAYLOAD_CHARS) {
            return sb.substring(0, MAX_LOGGED_PAYLOAD_CHARS) + "...(truncated)";
        }
        return sb.toString();
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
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
