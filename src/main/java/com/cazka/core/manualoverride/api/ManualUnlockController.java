package com.cazka.core.manualoverride.api;

import com.cazka.core.common.response.ApiResponse;
import com.cazka.core.config.JwtPrincipal;
import com.cazka.core.manualoverride.api.dto.ManualUnlockRequest;
import com.cazka.core.manualoverride.api.dto.ManualUnlockResponse;
import com.cazka.core.manualoverride.application.ManualUnlockUseCase;
import java.time.Clock;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/lockers")
public class ManualUnlockController {

    private final ManualUnlockUseCase manualUnlockUseCase;
    private final Clock clock;

    public ManualUnlockController(ManualUnlockUseCase manualUnlockUseCase, Clock clock) {
        this.manualUnlockUseCase = manualUnlockUseCase;
        this.clock = clock;
    }

    @PostMapping("/{lockerId}/manual-unlock")
    public ResponseEntity<ApiResponse<ManualUnlockResponse>> manualUnlock(
            @PathVariable("lockerId") UUID lockerId,
            @RequestBody(required = false) ManualUnlockRequest request,
            Authentication authentication) {
        UUID actorUserId = extractActorId(authentication);
        ManualUnlockResponse data = manualUnlockUseCase.execute(lockerId, request, actorUserId);
        return ResponseEntity.ok(
                ApiResponse.ok(
                        "MANUAL_UNLOCK_SENT",
                        "Perintah buka kunci manual berhasil dikirim ke loker.",
                        data,
                        clock.instant()));
    }

    private UUID extractActorId(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof JwtPrincipal principal)) {
            throw new AccessDeniedException("Principal tidak valid");
        }
        return principal.getUserId();
    }
}
