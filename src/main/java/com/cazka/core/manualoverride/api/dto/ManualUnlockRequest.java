package com.cazka.core.manualoverride.api.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class ManualUnlockRequest {

    private String reason;
    private boolean forceCompleteActiveSession = true;
}
