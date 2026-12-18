package com.zeltrio.vishva.crm;

import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.model.CrmSyncCursor;
import com.zeltrio.vishva.repository.CrmSyncCursorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Fallback polling scheduler for CRMs/ERPs that do not support outbound webhooks.
 * Activate by setting CRM_POLL_ENABLED=true and CRM_BASE_URL in .env.
 */
@Component
@ConditionalOnProperty(name = "vishva.crm.poll-enabled", havingValue = "true")
public class CrmPollingScheduler {

    private static final Logger log = LoggerFactory.getLogger(CrmPollingScheduler.class);

    public record CrmPollResponse(
            List<CrmSyncService.OrderSyncRequest> orders,
            List<CrmSyncService.CustomerEventRequest> events
    ) {}

    private final VishvaProperties properties;
    private final CrmSyncCursorRepository cursorRepository;
    private final CrmSyncService crmSyncService;
    private final RestClient restClient;

    public CrmPollingScheduler(
            VishvaProperties properties,
            CrmSyncCursorRepository cursorRepository,
            CrmSyncService crmSyncService
    ) {
        this.properties = properties;
        this.cursorRepository = cursorRepository;
        this.crmSyncService = crmSyncService;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        String baseUrl = properties.crm() != null && properties.crm().baseUrl() != null
                ? properties.crm().baseUrl().trim()
                : "";
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .baseUrl(baseUrl)
                .build();
    }

    @Scheduled(fixedDelay = 60_000)
    public void pollCrmUpdates() {
        if (properties.crm() == null || properties.crm().baseUrl() == null || properties.crm().baseUrl().isBlank()) {
            return;
        }
        String provider = properties.crm().provider() != null ? properties.crm().provider() : "rest";
        CrmSyncCursor cursor = cursorRepository.findByProviderAndEntityType(provider, "UPDATES")
                .orElseGet(() -> {
                    CrmSyncCursor c = new CrmSyncCursor();
                    c.setProvider(provider);
                    c.setEntityType("UPDATES");
                    c.setLastSyncedAt(LocalDateTime.now().minusMinutes(5));
                    return cursorRepository.save(c);
                });

        LocalDateTime pollStart = LocalDateTime.now();
        String sinceIso = (cursor.getLastSyncedAt() != null ? cursor.getLastSyncedAt() : pollStart.minusMinutes(5))
                .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);

        try {
            CrmPollResponse resp = restClient.get()
                    .uri("/updates?since={since}", sinceIso)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.crm().apiKey())
                    .retrieve()
                    .body(CrmPollResponse.class);

            if (resp != null) {
                if (resp.orders() != null) {
                    resp.orders().forEach(crmSyncService::syncOrderAndNotify);
                }
                if (resp.events() != null) {
                    resp.events().forEach(crmSyncService::handleCustomerUpdateEvent);
                }
            }
            cursor.setLastSyncedAt(pollStart);
            cursorRepository.save(cursor);
        } catch (Exception ex) {
            log.warn("CRM polling cycle skipped due to error: {}", ex.getMessage());
        }
    }
}
