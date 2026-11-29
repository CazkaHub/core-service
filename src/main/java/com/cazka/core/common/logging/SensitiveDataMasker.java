package com.cazka.core.common.logging;

public final class SensitiveDataMasker {

    private SensitiveDataMasker() {}

    public static String mask(String value) {
        if (value == null || value.isBlank()) {
            return "****";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= 8) {
            return "****";
        }
        return trimmed.substring(0, 4) + "..." + trimmed.substring(trimmed.length() - 4);
    }
}
