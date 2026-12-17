package com.zeltrio.vishva.service;

import com.zeltrio.vishva.config.VishvaProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Verifies Meta X-Hub-Signature-256 HMAC signatures against raw webhook payloads.
 */
@Component
public class MetaSignatureVerifier {

    private final VishvaProperties properties;

    public MetaSignatureVerifier(VishvaProperties properties) {
        this.properties = properties;
    }

    public boolean isValid(byte[] rawBody, String signatureHeader) {
        String secret = properties.meta().appSecret();
        if (secret == null || secret.isBlank()) {
            // Allow local sandbox testing when app secret is omitted
            return true;
        }
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(rawBody);
            String expectedHeader = "sha256=" + HexFormat.of().formatHex(expected);
            return MessageDigest.isEqual(
                    expectedHeader.getBytes(StandardCharsets.UTF_8),
                    signatureHeader.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            return false;
        }
    }
}
