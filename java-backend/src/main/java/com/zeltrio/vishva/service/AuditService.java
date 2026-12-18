package com.zeltrio.vishva.service;

import com.zeltrio.vishva.model.AuditLog;
import com.zeltrio.vishva.repository.AuditLogRepository;
import com.zeltrio.vishva.security.PiiMasker;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists an immutable audit trail for CRM updates, status changes, escalations, and security events.
 */
@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void record(String actor, String action, String entityType, String entityId, String details) {
        AuditLog entry = new AuditLog();
        entry.setActor(PiiMasker.truncate(actor == null || actor.isBlank() ? "SYSTEM" : actor, 120));
        entry.setAction(PiiMasker.truncate(action, 80));
        entry.setEntityType(PiiMasker.truncate(entityType, 64));
        entry.setEntityId(PiiMasker.truncate(entityId, 120));
        entry.setDetails(PiiMasker.truncate(details, 500));
        auditLogRepository.save(entry);
    }
}
