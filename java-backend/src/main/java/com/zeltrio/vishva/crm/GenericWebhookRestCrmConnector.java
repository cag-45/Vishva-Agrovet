package com.zeltrio.vishva.crm;

import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.model.CustomerOrder;
import com.zeltrio.vishva.model.Lead;
import com.zeltrio.vishva.model.LeadStatus;
import com.zeltrio.vishva.repository.CustomerOrderRepository;
import com.zeltrio.vishva.security.PhoneNormalizer;
import com.zeltrio.vishva.security.PiiMasker;
import com.zeltrio.vishva.service.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ready-to-plug REST CRM adapter.
 * Activate by setting CRM_PROVIDER=rest, CRM_BASE_URL, and CRM_API_KEY in .env.
 *
 * Integration team: only adjust the endpoint paths and JSON field names below to match
 * Vishva Agrovet's specific CRM (e.g., Zoho, LeadSquared, Tally Bridge, or custom CRM).
 */
@Component
@ConditionalOnProperty(name = "vishva.crm.provider", havingValue = "rest")
public class GenericWebhookRestCrmConnector implements CrmConnector {

    private static final Logger log = LoggerFactory.getLogger(GenericWebhookRestCrmConnector.class);

    private final VishvaProperties properties;
    private final CustomerOrderRepository orderRepository;
    private final AuditService auditService;
    private final RestClient restClient;

    public GenericWebhookRestCrmConnector(
            VishvaProperties properties,
            CustomerOrderRepository orderRepository,
            AuditService auditService
    ) {
        this.properties = properties;
        this.orderRepository = orderRepository;
        this.auditService = auditService;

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

    @Override
    public String providerName() {
        return "rest";
    }

    @Override
    public void pushNewLead(Lead lead) {
        if (!isConfigured()) return;
        try {
            Map<String, Object> body = Map.of(
                    "phone", lead.getPhone(),
                    "name", lead.getName(),
                    "language", lead.getLanguage(),
                    "customerType", lead.getCustomerType(),
                    "product", lead.getProduct(),
                    "district", lead.getDistrict(),
                    "assignedDesk", lead.getAssignedDesk(),
                    "scale", lead.getHerdOrAcres(),
                    "status", lead.getStatus().name()
            );
            restClient.post()
                    .uri("/leads")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.crm().apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            auditService.record("REST_CRM", "CRM_LEAD_PUSHED", "LEAD",
                    PiiMasker.maskPhone(lead.getPhone()), "Synced new lead to CRM");
        } catch (Exception ex) {
            // Never fail the customer's WhatsApp reply if the external CRM is briefly offline
            log.error("Failed pushing lead {} to external CRM: {}",
                    PiiMasker.maskPhone(lead.getPhone()), ex.getMessage());
        }
    }

    @Override
    public void pushLeadStatusChange(String phone, LeadStatus status, String updatedByEmployee) {
        if (!isConfigured()) return;
        String normalizedPhone = PhoneNormalizer.normalize(phone);
        try {
            Map<String, Object> body = Map.of(
                    "phone", normalizedPhone,
                    "status", status.name(),
                    "updatedBy", updatedByEmployee == null ? "SYSTEM" : updatedByEmployee
            );
            restClient.post()
                    .uri("/leads/status")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.crm().apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            auditService.record("REST_CRM", "CRM_STATUS_PUSHED", "LEAD",
                    PiiMasker.maskPhone(normalizedPhone), "Status=" + status.name());
        } catch (Exception ex) {
            log.error("Failed pushing status {} for {} to external CRM: {}",
                    status, PiiMasker.maskPhone(normalizedPhone), ex.getMessage());
        }
    }

    @Override
    public Optional<CustomerOrder> lookupLiveOrder(String orderNoOrPhone) {
        // Primary lookup uses local PostgreSQL synced by webhook/poller for fast <5ms responses
        Optional<CustomerOrder> byNo = orderRepository.findByOrderNoIgnoreCase(orderNoOrPhone.trim());
        if (byNo.isPresent()) return byNo;
        String normalized = PhoneNormalizer.normalize(orderNoOrPhone);
        List<CustomerOrder> byPhone = orderRepository.findTop5ByCustomerPhoneOrderByUpdatedAtDesc(normalized);
        return byPhone.isEmpty() ? Optional.empty() : Optional.of(byPhone.get(0));
    }

    private boolean isConfigured() {
        return properties.crm() != null
                && properties.crm().baseUrl() != null && !properties.crm().baseUrl().isBlank()
                && properties.crm().apiKey() != null && !properties.crm().apiKey().isBlank();
    }
}
