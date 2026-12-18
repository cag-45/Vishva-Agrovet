package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.Lead;
import com.zeltrio.vishva.model.LeadStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LeadRepository extends JpaRepository<Lead, Long> {
    Optional<Lead> findByPhone(String phone);
    List<Lead> findAllByOrderByUpdatedAtDesc();

    List<Lead> findByFollowupSentFalseAndFollowupDueLessThanEqualAndStatusNotIn(
            LocalDate dueDate,
            Collection<LeadStatus> excludedStatuses
    );

    List<Lead> findByStatusAndSlaEscalatedAtIsNullAndCreatedAtLessThanEqual(
            LeadStatus status,
            LocalDateTime cutoff
    );
}
