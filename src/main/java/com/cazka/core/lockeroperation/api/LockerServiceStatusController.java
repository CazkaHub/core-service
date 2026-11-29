package com.cazka.core.lockeroperation.api;

import com.cazka.core.common.response.ApiResponse;
import com.cazka.core.config.JwtPrincipal;
import com.cazka.core.lockeroperation.api.dto.LockerServiceStatusRequest;
import com.cazka.core.lockeroperation.api.dto.LockerServiceStatusResponse;
import com.cazka.core.lockeroperation.application.LockerServiceStatusUseCase;
import jakarta.validation.Valid;
import java.time.Clock;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/lockers")
public class LockerServiceStatusController {

    private final LockerServiceStatusUseCase lockerServiceStatusUseCase;
    private final Clock clock;

    public LockerServiceStatusController(
            LockerServiceStatusUseCase lockerServiceStatusUseCase, Clock clock) {
        this.lockerServiceStatusUseCase = lockerServiceStatusUseCase;
        this.clock = clock;
    }

    @PatchMapping("/{lockerId}/service-status")
    public ResponseEntity<ApiResponse<LockerServiceStatusResponse>> updateServiceStatus(
            @PathVariable("lockerId") UUID lockerId,
            @Valid @RequestBody LockerServiceStatusRequest request,
            Authentication authentication) {
        UUID actorUserId = extractActorId(authentication);
        LockerServiceStatusResponse data =
                lockerServiceStatusUseCase.execute(lockerId, request, actorUserId);
        return ResponseEntity.ok(
                ApiResponse.ok(
                        "LOCKER_STATUS_CHANGED",
                        "Status operasional loker berhasil diperbarui.",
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
