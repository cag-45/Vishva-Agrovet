package com.zeltrio.vishva.scheduler;

import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.model.Lead;
import com.zeltrio.vishva.model.LeadStatus;
import com.zeltrio.vishva.repository.LeadRepository;
import com.zeltrio.vishva.security.PiiMasker;
import com.zeltrio.vishva.service.AuditService;
import com.zeltrio.vishva.service.NotificationOutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Escalates untouched NEW leads to Desk Managers / Admins after the configured SLA window.
 */
@Component
public class SlaEscalationScheduler {

    private static final Logger log = LoggerFactory.getLogger(SlaEscalationScheduler.class);

    private final LeadRepository leadRepository;
    private final NotificationOutboxService outboxService;
    private final AuditService auditService;
    private final VishvaProperties properties;

    public SlaEscalationScheduler(
            LeadRepository leadRepository,
            NotificationOutboxService outboxService,
            AuditService auditService,
            VishvaProperties properties
    ) {
        this.leadRepository = leadRepository;
        this.outboxService = outboxService;
        this.auditService = auditService;
        this.properties = properties;
    }

    @Scheduled(fixedDelay = 900_000)
    @Transactional
    public void escalateOverdueNewLeads() {
        int slaHours = properties.slaHours() > 0 ? properties.slaHours() : 2;
        LocalDateTime cutoff = LocalDateTime.now().minusHours(slaHours);

        List<Lead> overdue = leadRepository.findByStatusAndSlaEscalatedAtIsNullAndCreatedAtLessThanEqual(
                LeadStatus.NEW, cutoff
        );
        if (overdue.isEmpty()) return;

        log.warn("SLA Escalation: found {} NEW leads untouched for {}+ hours", overdue.size(), slaHours);
        for (Lead lead : overdue) {
            outboxService.enqueueManagerEscalation(
                    "sla:" + lead.getPhone() + ":" + lead.getCreatedAt(),
                    lead.getAssignedDesk(),
                    lead.getName(),
                    lead.getPhone(),
                    "SLA BREACH (" + slaHours + "h untouched): " + lead.getProduct() + " | " + lead.getDistrict(),
                    "Follow up immediately with customer"
            );
            lead.setSlaEscalatedAt(LocalDateTime.now());
            leadRepository.save(lead);
            auditService.record(
                    "SLA_SCHEDULER",
                    "SLA_ESCALATED",
                    "LEAD",
                    PiiMasker.maskPhone(lead.getPhone()),
                    "Escalated untouched NEW lead after " + slaHours + "h for desk " + lead.getAssignedDesk()
            );
        }
    }
}
