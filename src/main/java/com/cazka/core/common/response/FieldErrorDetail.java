package com.cazka.core.common.response;

public class FieldErrorDetail {

    private final String field;
    private final String reason;

    public FieldErrorDetail(String field, String reason) {
        this.field = field;
        this.reason = reason;
    }

    public String getField() {
        return field;
    }

    public String getReason() {
        return reason;
    }
}
