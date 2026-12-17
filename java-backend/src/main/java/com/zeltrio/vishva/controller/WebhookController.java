package com.zeltrio.vishva.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.service.ConversationService;
import com.zeltrio.vishva.service.MetaSignatureVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);

    private final VishvaProperties properties;
    private final MetaSignatureVerifier signatureVerifier;
    private final ConversationService conversationService;
    private final ObjectMapper objectMapper;

    public WebhookController(
            VishvaProperties properties,
            MetaSignatureVerifier signatureVerifier,
            ConversationService conversationService,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.signatureVerifier = signatureVerifier;
        this.conversationService = conversationService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "service", "vishva-wa-automation");
    }

    @GetMapping("/webhook/vishva-wa")
    public ResponseEntity<String> verifyWebhook(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge
    ) {
        if ("subscribe".equals(mode) && properties.meta().verifyToken().equals(token)) {
            log.info("Meta webhook verified successfully");
            return ResponseEntity.ok(challenge != null ? challenge : "");
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Forbidden");
    }

    @PostMapping("/webhook/vishva-wa")
    public ResponseEntity<String> receiveEvent(
            @RequestBody byte[] rawBody,
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature
    ) {
        if (!signatureVerifier.isValid(rawBody, signature)) {
            log.warn("Rejected webhook with invalid X-Hub-Signature-256");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Invalid signature");
        }
        try {
            JsonNode root = objectMapper.readTree(rawBody);
            // Process on Java 21 virtual thread so Meta receives 200 OK in <5ms
            Thread.startVirtualThread(() -> {
                try {
                    conversationService.processWebhookPayload(root);
                } catch (Exception ex) {
                    log.error("Error processing webhook payload", ex);
                }
            });
            return ResponseEntity.ok("EVENT_RECEIVED");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Invalid JSON");
        }
    }
}
