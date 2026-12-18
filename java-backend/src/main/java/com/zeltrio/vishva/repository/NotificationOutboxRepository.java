package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.NotificationOutbox;
import com.zeltrio.vishva.model.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {
    boolean existsByIdempotencyKey(String idempotencyKey);
    List<NotificationOutbox> findTop20ByStatusInAndNextRetryAtLessThanEqualOrderByCreatedAtAsc(
            List<OutboxStatus> statuses,
            LocalDateTime now
    );
    long countByStatus(OutboxStatus status);
}
