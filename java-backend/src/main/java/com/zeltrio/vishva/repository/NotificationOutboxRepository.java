package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.NotificationOutbox;
import com.zeltrio.vishva.model.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {
    boolean existsByIdempotencyKey(String idempotencyKey);

    @Query("""
            SELECT o FROM NotificationOutbox o
            WHERE o.status IN :statuses
              AND o.nextRetryAt <= :now
              AND (o.lockedUntil IS NULL OR o.lockedUntil <= :now)
            ORDER BY o.createdAt ASC
            """)
    List<NotificationOutbox> findDueUnlocked(
            @Param("statuses") List<OutboxStatus> statuses,
            @Param("now") LocalDateTime now
    );

    long countByStatus(OutboxStatus status);
}
