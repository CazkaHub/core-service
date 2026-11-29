package com.cazka.core.tap.api;

import com.cazka.core.common.response.ApiResponse;
import com.cazka.core.tap.api.dto.HardwareStateEventRequest;
import com.cazka.core.tap.api.dto.TapEventOutcomeResponse;
import com.cazka.core.tap.api.dto.TapEventRequest;
import com.cazka.core.tap.api.dto.TelemetryEventRequest;
import com.cazka.core.tap.application.TapOrchestrationService;
import jakarta.validation.Valid;
import java.time.Clock;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/iot")
public class IotBridgeInternalController {

    private final TapOrchestrationService tapOrchestrationService;
    private final Clock clock;

    public IotBridgeInternalController(
            TapOrchestrationService tapOrchestrationService, Clock clock) {
        this.tapOrchestrationService = tapOrchestrationService;
        this.clock = clock;
    }

    @PostMapping("/tap")
    public ResponseEntity<ApiResponse<TapEventOutcomeResponse>> handleTap(
            @Valid @RequestBody TapEventRequest request) {
        TapEventOutcomeResponse outcome = tapOrchestrationService.processTap(request);
        String code = outcome.isAccepted() ? "TAP_PROCESSED" : outcome.getResultCode();
        return ResponseEntity.ok(
                ApiResponse.ok(code, outcome.getMessage(), outcome, clock.instant()));
    }

    @PostMapping("/hardware-state")
    public ResponseEntity<ApiResponse<Void>> handleHardwareState(
            @Valid @RequestBody HardwareStateEventRequest request) {
        tapOrchestrationService.processHardwareState(request);
        return ResponseEntity.ok(
                ApiResponse.ok(
                        "HARDWARE_STATE_FORWARDED",
                        "Hardware state berhasil diteruskan ke Session Service",
                        null,
                        clock.instant()));
    }

    @PostMapping("/telemetry")
    public ResponseEntity<ApiResponse<Void>> handleTelemetry(
            @Valid @RequestBody TelemetryEventRequest request) {
        tapOrchestrationService.processTelemetry(request);
        return ResponseEntity.ok(
                ApiResponse.ok(
                        "TELEMETRY_FORWARDED",
                        "Telemetri berhasil diteruskan ke Telemetry Service",
                        null,
                        clock.instant()));
    }
}
