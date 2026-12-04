package com.cazka.core.integration.device;

import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import jakarta.annotation.PostConstruct;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "cazka.core.mqtt-transport-mode", havingValue = "stub")
public class StubDeviceMessagingAdapter implements DeviceMessagingPort {

    @PostConstruct
    void logStubModeWarning() {
        log.warn(
                "MQTT transport is running in STUB mode (cazka.core.mqtt-transport-mode=stub) — NOT connected to AWS IoT Core and NOT listening to uplink topics");
    }

    @Override
    public String publishCommand(
            UUID deviceId, CommandAction action, Map<String, Object> metadata) {
        String commandId = "cmd-" + UUID.randomUUID().toString().substring(0, 8);
        String topic = "chargelocker/v1/down/" + deviceId + "/command";
        log.info(
                "Published MQTT-04 command (stub): commandId={}, deviceId={}, topic={}, action={}, qos=1, retained=false",
                commandId,
                deviceId,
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
        String topic = "chargelocker/v1/down/" + deviceId + "/display";
        log.info(
                "Published MQTT-05 display (stub): deviceId={}, topic={}, screenType={}, title={}, qos=1, retained=true",
                deviceId,
                topic,
                screenType,
                title);
    }
}
