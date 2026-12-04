package com.cazka.core.manualoverride.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ManualUnlockResponse {

    private final String commandId;
    private final UUID lockerId;
    private final UUID deviceId;
    private final String action;
    private final UUID forceClosedSessionId;
    private final Instant sentAt;
}
