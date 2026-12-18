package com.zeltrio.vishva.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.model.InboundWebhookEvent;
import com.zeltrio.vishva.repository.InboundWebhookEventRepository;
import com.zeltrio.vishva.security.PiiMasker;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Persists every incoming Meta webhook payload before returning 200 OK, processes it
 * on a managed virtual-thread executor, and automatically recovers failed events.
 */
@Service
public class WebhookIngestionService {

    private static final Logger log = LoggerFactory.getLogger(WebhookIngestionService.class);
    private static final int MAX_ATTEMPTS = 5;

    private final InboundWebhookEventRepository eventRepository;
    private final ConversationService conversationService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public WebhookIngestionService(
            InboundWebhookEventRepository eventRepository,
            ConversationService conversationService,
            ObjectMapper objectMapper,
            TransactionTemplate txTemplate
    ) {
        this.eventRepository = eventRepository;
        this.conversationService = conversationService;
        this.objectMapper = objectMapper;
        this.txTemplate = txTemplate;
    }

    public void ingestAndDispatch(byte[] rawBody, JsonNode parsedRoot) {
        String rawJson = new String(rawBody, StandardCharsets.UTF_8);
        String eventHash = sha256(rawBody);

        InboundWebhookEvent persisted = txTemplate.execute(status -> {
            if (eventRepository.findByEventHash(eventHash).isPresent()) {
                return null;
            }
            InboundWebhookEvent evt = new InboundWebhookEvent();
            evt.setEventHash(eventHash);
            evt.setPayloadJson(rawJson);
            evt.setStatus("RECEIVED");
            return eventRepository.save(evt);
        });

        if (persisted == null) {
            log.debug("Duplicate raw webhook payload ignored (hash={})", eventHash.substring(0, 12));
            return;
        }

        executor.submit(() -> processStoredEvent(persisted.getId(), parsedRoot));
    }

    @Scheduled(fixedDelay = 15000)
    public void recoverUnprocessedEvents() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(10);
        List<InboundWebhookEvent> stuck = eventRepository
                .findTop20ByStatusInAndAttemptsLessThanAndReceivedAtLessThanEqualOrderByReceivedAtAsc(
                        List.of("RECEIVED", "FAILED"),
                        MAX_ATTEMPTS,
                        cutoff
                );
        for (InboundWebhookEvent evt : stuck) {
            try {
                JsonNode root = objectMapper.readTree(evt.getPayloadJson());
                processStoredEvent(evt.getId(), root);
            } catch (Exception ex) {
                markEventFailed(evt.getId(), ex.getMessage());
            }
        }
    }

    public void processStoredEvent(Long eventId, JsonNode root) {
        try {
            conversationService.processWebhookPayload(root);
            txTemplate.executeWithoutResult(status -> eventRepository.findById(eventId).ifPresent(evt -> {
                evt.setStatus("PROCESSED");
                evt.setAttempts(evt.getAttempts() + 1);
                evt.setLastError(null);
                evt.setProcessedAt(LocalDateTime.now());
                eventRepository.save(evt);
            }));
        } catch (Exception ex) {
            log.error("Error processing stored webhook event {}: {}", eventId, ex.getMessage(), ex);
            markEventFailed(eventId, ex.getMessage());
        }
    }

    private void markEventFailed(Long eventId, String errorMsg) {
        txTemplate.executeWithoutResult(status -> eventRepository.findById(eventId).ifPresent(evt -> {
            int nextAttempts = evt.getAttempts() + 1;
            evt.setAttempts(nextAttempts);
            evt.setLastError(PiiMasker.truncate(errorMsg, 490));
            evt.setStatus(nextAttempts >= MAX_ATTEMPTS ? "DEAD" : "FAILED");
            eventRepository.save(evt);
        }));
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private String sha256(byte[] raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
