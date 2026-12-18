package com.zeltrio.vishva.security;

/**
 * Masks sensitive customer/employee PII before writing logs or audit summaries.
 */
public final class PiiMasker {

    private PiiMasker() {}

    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return "-";
        String trimmed = phone.trim();
        if (trimmed.length() <= 4) return "****";
        return trimmed.substring(0, 2) + "*".repeat(trimmed.length() - 6) + trimmed.substring(trimmed.length() - 4);
    }

    public static String truncate(String value, int maxLen) {
        if (value == null) return null;
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
