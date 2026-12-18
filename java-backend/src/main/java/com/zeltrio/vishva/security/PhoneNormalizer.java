package com.zeltrio.vishva.security;

/**
 * Normalizes phone numbers from CRMs, Excel, and WhatsApp into Meta's E.164 digits format (e.g. 919876543210).
 * Why: CRMs often store "+91 98765-43210" or "09876543210", whereas Meta sends "919876543210".
 */
public final class PhoneNormalizer {

    private PhoneNormalizer() {}

    public static String normalize(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return "";
        }
        String digits = rawPhone.replaceAll("[^0-9]", "");
        // Strip single leading 0 on Indian 11-digit mobile numbers (e.g., 09876543210 -> 9876543210)
        if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        // Prefix India country code 91 for standard 10-digit Indian mobile numbers
        if (digits.length() == 10 && digits.charAt(0) >= '6' && digits.charAt(0) <= '9') {
            return "91" + digits;
        }
        return digits;
    }
}
