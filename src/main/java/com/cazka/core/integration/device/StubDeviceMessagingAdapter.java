package com.cazka.core.integration.device;

import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "cazka.core.mqtt-transport-mode",
        havingValue = "stub",
        matchIfMissing = true)
public class StubDeviceMessagingAdapter implements DeviceMessagingPort {

    private static final Logger log = LoggerFactory.getLogger(StubDeviceMessagingAdapter.class);

    @Override
    public String publishCommand(
            UUID deviceId, CommandAction action, Map<String, Object> metadata) {
        String commandId = "cmd-" + UUID.randomUUID().toString().substring(0, 8);
        String topic = "chargelocker/v1/down/" + deviceId + "/command";
        log.info(
                "Published MQTT-04 command: commandId={}, topic={}, action={}",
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
        String topic = "chargelocker/v1/down/" + deviceId + "/display";
        log.info(
                "Published MQTT-05 display: topic={}, screenType={}, title={}",
                topic,
                screenType,
                title);
    }
}
