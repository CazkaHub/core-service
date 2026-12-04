package com.cazka.core.lockeroperation.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class LockerServiceStatusRequest {

    @NotBlank(message = "status wajib diisi")
    private String status;

    private String reason;
}
