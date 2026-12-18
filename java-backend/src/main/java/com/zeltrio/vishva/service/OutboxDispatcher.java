package com.zeltrio.vishva.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.model.NotificationOutbox;
import com.zeltrio.vishva.model.OutboxStatus;
import com.zeltrio.vishva.model.WhatsappDeliveryLog;
import com.zeltrio.vishva.repository.NotificationOutboxRepository;
import com.zeltrio.vishva.repository.WhatsappDeliveryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Periodically dispatches queued WhatsApp notifications with exponential retry backoff.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final int[] BACKOFF_SECONDS = {30, 120, 600, 1800, 7200};

    private final NotificationOutboxRepository outboxRepository;
    private final WhatsappDeliveryLogRepository deliveryLogRepository;
    private final MetaWhatsAppClient whatsAppClient;
    private final ObjectMapper objectMapper;

    public OutboxDispatcher(
            NotificationOutboxRepository outboxRepository,
            WhatsappDeliveryLogRepository deliveryLogRepository,
            MetaWhatsAppClient whatsAppClient,
            ObjectMapper objectMapper
    ) {
        this.outboxRepository = outboxRepository;
        this.deliveryLogRepository = deliveryLogRepository;
        this.whatsAppClient = whatsAppClient;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 3000)
    @Transactional
    public void dispatchPending() {
        List<NotificationOutbox> batch = outboxRepository
                .findTop20ByStatusInAndNextRetryAtLessThanEqualOrderByCreatedAtAsc(
                        List.of(OutboxStatus.PENDING, OutboxStatus.FAILED),
                        LocalDateTime.now()
                );

        for (NotificationOutbox item : batch) {
            processItem(item);
        }
    }

    public void processItem(NotificationOutbox item) {
        try {
            Map<String, Object> payload = objectMapper.readValue(
                    item.getPayloadJson(), new TypeReference<>() {}
            );
            MetaWhatsAppClient.SendResult result = whatsAppClient.sendPayloadDetailed(payload);
            item.setAttempts(item.getAttempts() + 1);

            if (result.ok()) {
                item.setStatus(OutboxStatus.SENT);
                item.setLastError(null);
                outboxRepository.save(item);
                recordDeliveryLog(item, result.wamid(), "sent", null);
            } else {
                markFailed(item, result.error());
            }
        } catch (Exception ex) {
            item.setAttempts(item.getAttempts() + 1);
            markFailed(item, ex.getMessage());
        }
    }

    private void markFailed(NotificationOutbox item, String error) {
        String truncated = error == null ? "Unknown error" : error.substring(0, Math.min(error.length(), 490));
        item.setLastError(truncated);
        if (item.getAttempts() >= MAX_ATTEMPTS) {
            item.setStatus(OutboxStatus.DEAD);
            log.error("Outbox notification {} moved to DEAD after {} attempts: {}",
                    item.getId(), item.getAttempts(), truncated);
            recordDeliveryLog(item, null, "failed", truncated);
        } else {
            int delaySec = BACKOFF_SECONDS[Math.min(item.getAttempts() - 1, BACKOFF_SECONDS.length - 1)];
            item.setStatus(OutboxStatus.FAILED);
            item.setNextRetryAt(LocalDateTime.now().plusSeconds(delaySec));
            log.warn("Outbox notification {} failed (attempt {}), retrying in {}s",
                    item.getId(), item.getAttempts(), delaySec);
        }
        outboxRepository.save(item);
    }

    private void recordDeliveryLog(NotificationOutbox item, String wamid, String status, String errMsg) {
        if (wamid != null && deliveryLogRepository.findByWamid(wamid).isPresent()) {
            return;
        }
        WhatsappDeliveryLog logRow = new WhatsappDeliveryLog();
        logRow.setWamid(wamid);
        logRow.setOutboxId(item.getId());
        logRow.setRecipientPhone(item.getRecipientPhone());
        logRow.setStatus(status);
        logRow.setErrorMessage(errMsg);
        deliveryLogRepository.save(logRow);
    }
}
