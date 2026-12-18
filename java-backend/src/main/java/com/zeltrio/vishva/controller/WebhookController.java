package com.zeltrio.vishva.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.security.SimpleRateLimiter;
import com.zeltrio.vishva.service.MetaSignatureVerifier;
import com.zeltrio.vishva.service.WebhookIngestionService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@RestController
public class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);

    private final VishvaProperties properties;
    private final MetaSignatureVerifier signatureVerifier;
    private final WebhookIngestionService ingestionService;
    private final SimpleRateLimiter rateLimiter;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public WebhookController(
            VishvaProperties properties,
            MetaSignatureVerifier signatureVerifier,
            WebhookIngestionService ingestionService,
            SimpleRateLimiter rateLimiter,
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.signatureVerifier = signatureVerifier;
        this.ingestionService = ingestionService;
        this.rateLimiter = rateLimiter;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return ResponseEntity.ok(Map.of("status", "ok", "db", "up", "service", "vishva-wa-automation"));
        } catch (Exception ex) {
            log.error("Healthcheck DB failure: {}", ex.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("status", "degraded", "db", "down", "service", "vishva-wa-automation"));
        }
    }

    @GetMapping("/webhook/vishva-wa")
    public ResponseEntity<String> verifyWebhook(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge
    ) {
        String expected = properties.meta().verifyToken();
        boolean tokenOk = expected != null && token != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8)
        );
        if ("subscribe".equals(mode) && tokenOk) {
            log.info("Meta webhook verified successfully");
            return ResponseEntity.ok(challenge != null ? challenge : "");
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Forbidden");
    }

    @PostMapping("/webhook/vishva-wa")
    public ResponseEntity<String> receiveEvent(
            @RequestBody byte[] rawBody,
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature,
            HttpServletRequest request
    ) {
        String clientIp = extractClientIp(request);
        if (!rateLimiter.allow("wa:" + clientIp)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body("Rate limit exceeded");
        }
        if (!signatureVerifier.isValid(rawBody, signature)) {
            log.warn("Rejected webhook with invalid X-Hub-Signature-256 from {}", clientIp);
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Invalid signature");
        }
        try {
            JsonNode root = objectMapper.readTree(rawBody);
            ingestionService.ingestAndDispatch(rawBody, root);
            return ResponseEntity.ok("EVENT_RECEIVED");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Invalid JSON");
        }
    }

    private String extractClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
