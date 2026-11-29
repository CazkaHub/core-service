package com.cazka.core.common.error;

import com.cazka.core.common.response.ApiErrorResponse;
import com.cazka.core.common.response.FieldErrorDetail;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final Clock clock;

    public GlobalExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(CoreException.class)
    public ResponseEntity<ApiErrorResponse> handleCoreException(CoreException ex) {
        return ResponseEntity.status(ex.getHttpStatus())
                .body(
                        ApiErrorResponse.of(
                                ex.getErrorCode(), ex.getMessage(), null, clock.instant()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        List<FieldErrorDetail> details =
                ex.getBindingResult().getFieldErrors().stream()
                        .map(e -> new FieldErrorDetail(e.getField(), e.getDefaultMessage()))
                        .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(
                        ApiErrorResponse.of(
                                "ERR_VALIDATION", "Request tidak valid", details, clock.instant()));
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadRequest() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(
                        ApiErrorResponse.of(
                                "ERR_INVALID_REQUEST",
                                "Format parameter atau body tidak valid",
                                null,
                                clock.instant()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(
                        ApiErrorResponse.of(
                                "ERR_NOT_FOUND",
                                "Endpoint atau resource tidak ditemukan",
                                null,
                                clock.instant()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        log.error("Unhandled exception in core-service", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(
                        ApiErrorResponse.of(
                                "ERR_INTERNAL_SERVER",
                                "Terjadi kesalahan internal pada server",
                                null,
                                clock.instant()));
    }
}
