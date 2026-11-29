package com.cazka.core.common.error;

import org.springframework.http.HttpStatus;

public class CoreException extends RuntimeException {

    private final String errorCode;
    private final HttpStatus httpStatus;

    public CoreException(String errorCode, String message, HttpStatus httpStatus) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
