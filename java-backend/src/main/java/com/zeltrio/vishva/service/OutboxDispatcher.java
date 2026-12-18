package com.zeltrio.vishva.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.model.NotificationOutbox;
import com.zeltrio.vishva.model.OutboxStatus;
import com.zeltrio.vishva.model.WhatsappDeliveryLog;
import com.zeltrio.vishva.repository.NotificationOutboxRepository;
import com.zeltrio.vishva.repository.WhatsappDeliveryLogRepository;
import com.zeltrio.vishva.security.PiiMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Dispatches queued WhatsApp notifications using short DB lease transactions so
 * HTTP calls to Meta never hold database connections open.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final int BATCH_SIZE = 20;
    private static final int[] BACKOFF_SECONDS = {30, 120, 600, 1800, 7200};

    private final NotificationOutboxRepository outboxRepository;
    private final WhatsappDeliveryLogRepository deliveryLogRepository;
    private final MetaWhatsAppClient whatsAppClient;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    public OutboxDispatcher(
            NotificationOutboxRepository outboxRepository,
            WhatsappDeliveryLogRepository deliveryLogRepository,
            MetaWhatsAppClient whatsAppClient,
            ObjectMapper objectMapper,
            TransactionTemplate txTemplate
    ) {
        this.outboxRepository = outboxRepository;
        this.deliveryLogRepository = deliveryLogRepository;
        this.whatsAppClient = whatsAppClient;
        this.objectMapper = objectMapper;
        this.txTemplate = txTemplate;
    }

    @Scheduled(fixedDelay = 3000)
    public void dispatchPending() {
        List<NotificationOutbox> leased = leaseBatch();
        for (NotificationOutbox item : leased) {
            processLeasedItem(item);
        }
    }

    private List<NotificationOutbox> leaseBatch() {
        List<NotificationOutbox> batch = txTemplate.execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            List<NotificationOutbox> due = outboxRepository.findDueUnlocked(
                    List.of(OutboxStatus.PENDING, OutboxStatus.FAILED), now
            );
            List<NotificationOutbox> slice = due.size() > BATCH_SIZE ? due.subList(0, BATCH_SIZE) : due;
            LocalDateTime leaseUntil = now.plusSeconds(60);
            for (NotificationOutbox item : slice) {
                item.setLockedUntil(leaseUntil);
            }
            return outboxRepository.saveAll(slice);
        });
        return batch == null ? Collections.emptyList() : batch;
    }

    private void processLeasedItem(NotificationOutbox item) {
        try {
            Map<String, Object> payload = objectMapper.readValue(
                    item.getPayloadJson(), new TypeReference<>() {}
            );
            MetaWhatsAppClient.SendResult result = whatsAppClient.sendPayloadDetailed(payload);
            txTemplate.executeWithoutResult(status -> finalizeItem(item.getId(), result));
        } catch (Exception ex) {
            MetaWhatsAppClient.SendResult err = new MetaWhatsAppClient.SendResult(false, null, ex.getMessage());
            txTemplate.executeWithoutResult(status -> finalizeItem(item.getId(), err));
        }
    }

    private void finalizeItem(Long itemId, MetaWhatsAppClient.SendResult result) {
        NotificationOutbox item = outboxRepository.findById(itemId).orElse(null);
        if (item == null) return;

        item.setAttempts(item.getAttempts() + 1);
        item.setLockedUntil(null);

        if (result.ok()) {
            item.setStatus(OutboxStatus.SENT);
            item.setLastError(null);
            outboxRepository.save(item);
            recordDeliveryLog(item, result.wamid(), "sent", null);
            return;
        }

        String truncated = result.error() == null ? "Unknown error" : PiiMasker.truncate(result.error(), 490);
        item.setLastError(truncated);
        if (item.getAttempts() >= MAX_ATTEMPTS) {
            item.setStatus(OutboxStatus.DEAD);
            log.error("Outbox {} moved to DEAD after {} attempts: {}", item.getId(), item.getAttempts(), truncated);
            recordDeliveryLog(item, null, "failed", truncated);
        } else {
            int delaySec = BACKOFF_SECONDS[Math.min(item.getAttempts() - 1, BACKOFF_SECONDS.length - 1)];
            item.setStatus(OutboxStatus.FAILED);
            item.setNextRetryAt(LocalDateTime.now().plusSeconds(delaySec));
            log.warn("Outbox {} failed (attempt {}), retrying in {}s", item.getId(), item.getAttempts(), delaySec);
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
