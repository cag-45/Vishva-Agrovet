package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.InboundWebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface InboundWebhookEventRepository extends JpaRepository<InboundWebhookEvent, Long> {
    Optional<InboundWebhookEvent> findByEventHash(String eventHash);
    List<InboundWebhookEvent> findTop20ByStatusInAndAttemptsLessThanAndReceivedAtLessThanEqualOrderByReceivedAtAsc(
            List<String> statuses,
            int maxAttempts,
            LocalDateTime cutoff
    );
}
