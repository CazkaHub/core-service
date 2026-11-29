package com.cazka.core.integration.device;

import com.cazka.core.tap.domain.CommandAction;
import com.cazka.core.tap.domain.DisplayScreenType;
import java.util.Map;
import java.util.UUID;

public interface DeviceMessagingPort {

    String publishCommand(UUID deviceId, CommandAction action, Map<String, Object> metadata);

    void publishDisplay(
            UUID deviceId,
            DisplayScreenType screenType,
            String title,
            String message,
            Map<String, Object> data);
}
