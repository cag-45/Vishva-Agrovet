package com.zeltrio.vishva.scheduler;

import com.zeltrio.vishva.model.Lead;
import com.zeltrio.vishva.model.LeadStatus;
import com.zeltrio.vishva.repository.LeadRepository;
import com.zeltrio.vishva.service.MetaWhatsAppClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Daily 10:00 AM IST job dispatching 7-day follow-up Meta templates to unconverted leads.
 */
@Component
public class FollowupScheduler {

    private static final Logger log = LoggerFactory.getLogger(FollowupScheduler.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final List<LeadStatus> SKIP_STATUSES = List.of(
            LeadStatus.CONVERTED, LeadStatus.CLOSED, LeadStatus.OPT_OUT
    );

    private final LeadRepository leadRepository;
    private final MetaWhatsAppClient whatsAppClient;

    public FollowupScheduler(LeadRepository leadRepository, MetaWhatsAppClient whatsAppClient) {
        this.leadRepository = leadRepository;
        this.whatsAppClient = whatsAppClient;
    }

    @Scheduled(cron = "0 0 10 * * *", zone = "Asia/Kolkata")
    public void sendDueFollowups() {
        LocalDate todayIst = LocalDate.now(IST);
        List<Lead> dueLeads = leadRepository.findByFollowupSentFalseAndFollowupDueLessThanEqualAndStatusNotIn(
                todayIst, SKIP_STATUSES
        );
        log.info("Running 7-day follow-up job for {} — found {} due leads", todayIst, dueLeads.size());

        for (Lead lead : dueLeads) {
            boolean sent = whatsAppClient.sendFollowupTemplate(
                    lead.getPhone(), lead.getName(), lead.getProduct(), lead.getLanguage()
            );
            if (sent) {
                lead.setFollowupSent(true);
                lead.setFollowupSentAt(LocalDateTime.now(IST));
                leadRepository.save(lead);
            }
            // Gentle pacing (~15 msgs/sec) for large daily batches
            try {
                Thread.sleep(70);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }
}
