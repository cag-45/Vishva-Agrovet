package com.zeltrio.vishva.scheduler;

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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Daily 10:00 AM IST job enqueuing 7-day follow-up Meta templates into the durable outbox.
 */
@Component
public class FollowupScheduler {

    private static final Logger log = LoggerFactory.getLogger(FollowupScheduler.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final List<LeadStatus> SKIP_STATUSES = List.of(
            LeadStatus.CONVERTED, LeadStatus.CLOSED, LeadStatus.OPT_OUT
    );

    private final LeadRepository leadRepository;
    private final NotificationOutboxService outboxService;
    private final AuditService auditService;

    public FollowupScheduler(
            LeadRepository leadRepository,
            NotificationOutboxService outboxService,
            AuditService auditService
    ) {
        this.leadRepository = leadRepository;
        this.outboxService = outboxService;
        this.auditService = auditService;
    }

    @Scheduled(cron = "0 0 10 * * *", zone = "Asia/Kolkata")
    @Transactional
    public void sendDueFollowups() {
        LocalDate todayIst = LocalDate.now(IST);
        List<Lead> dueLeads = leadRepository.findByFollowupSentFalseAndFollowupDueLessThanEqualAndStatusNotIn(
                todayIst, SKIP_STATUSES
        );
        log.info("Running 7-day follow-up job for {} — found {} due leads", todayIst, dueLeads.size());

        for (Lead lead : dueLeads) {
            outboxService.enqueueFollowupTemplate(lead);
            lead.setFollowupSent(true);
            lead.setFollowupSentAt(LocalDateTime.now(IST));
            leadRepository.save(lead);
            auditService.record(
                    "FOLLOWUP_SCHEDULER",
                    "FOLLOWUP_ENQUEUED",
                    "LEAD",
                    PiiMasker.maskPhone(lead.getPhone()),
                    "Queued 7-day follow-up for desk " + lead.getAssignedDesk()
            );
        }
    }
}
