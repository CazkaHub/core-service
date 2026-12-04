package com.cazka.core.common.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiErrorResponse {

    private final boolean success;
    private final String code;
    private final String message;
    private final List<FieldErrorDetail> errors;
    private final Instant timestamp;

    public static ApiErrorResponse of(
            String code, String message, List<FieldErrorDetail> errors, Instant timestamp) {
        return new ApiErrorResponse(false, code, message, errors, timestamp);
    }
}
