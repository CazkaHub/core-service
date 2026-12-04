package com.cazka.core.lockeroperation.api.dto;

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
public class LockerServiceStatusResponse {

    private final UUID lockerId;
    private final String status;
    private final String reason;
    private final boolean mqttCommandSent;
    private final Instant updatedAt;
}
