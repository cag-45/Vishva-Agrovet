package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.CrmSyncCursor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CrmSyncCursorRepository extends JpaRepository<CrmSyncCursor, Long> {
    Optional<CrmSyncCursor> findByProviderAndEntityType(String provider, String entityType);
}
