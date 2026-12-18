package com.zeltrio.vishva.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.model.*;
import com.zeltrio.vishva.repository.EmployeeRepository;
import com.zeltrio.vishva.repository.NotificationOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Enqueues idempotent WhatsApp alerts for customers and employees into notification_outbox.
 */
@Service
public class NotificationOutboxService {

    private static final Logger log = LoggerFactory.getLogger(NotificationOutboxService.class);

    private final NotificationOutboxRepository outboxRepository;
    private final EmployeeRepository employeeRepository;
    private final MetaWhatsAppClient whatsAppClient;
    private final VishvaProperties properties;
    private final ObjectMapper objectMapper;

    public NotificationOutboxService(
            NotificationOutboxRepository outboxRepository,
            EmployeeRepository employeeRepository,
            MetaWhatsAppClient whatsAppClient,
            VishvaProperties properties,
            ObjectMapper objectMapper
    ) {
        this.outboxRepository = outboxRepository;
        this.employeeRepository = employeeRepository;
        this.whatsAppClient = whatsAppClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void enqueue(
            String idempotencyKey,
            String recipientType,
            String recipientPhone,
            String templateName,
            String languageCode,
            Map<String, Object> payload
    ) {
        if (recipientPhone == null || recipientPhone.isBlank()) return;
        if (outboxRepository.existsByIdempotencyKey(idempotencyKey)) {
            log.debug("Skipping duplicate outbox notification {}", idempotencyKey);
            return;
        }
        try {
            NotificationOutbox item = new NotificationOutbox();
            item.setIdempotencyKey(idempotencyKey);
            item.setRecipientType(recipientType);
            item.setRecipientPhone(recipientPhone.trim());
            item.setTemplateName(templateName);
            item.setLanguageCode(languageCode);
            item.setPayloadJson(objectMapper.writeValueAsString(payload));
            outboxRepository.save(item);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize WhatsApp payload", e);
        }
    }

    @Transactional
    public void enqueueFollowupTemplate(Lead lead) {
        boolean isTe = "TE".equalsIgnoreCase(lead.getLanguage());
        String templateName = isTe ? properties.meta().templateTe() : properties.meta().templateEn();
        String langCode = isTe ? "te" : "en";
        Map<String, Object> payload = whatsAppClient.buildTemplatePayload(
                lead.getPhone(), templateName, langCode, List.of(lead.getName(), lead.getProduct())
        );
        String key = "followup:" + lead.getPhone() + ":" + lead.getFollowupDue();
        enqueue(key, "CUSTOMER", lead.getPhone(), templateName, langCode, payload);
    }

    @Transactional
    public void enqueueCustomerOrderUpdate(CustomerOrder order, String detailsNote, String eventKey) {
        boolean isTe = "TE".equalsIgnoreCase(order.getLanguage());
        String langCode = isTe ? "te" : "en";
        String templateName = isTe ? properties.meta().templateOrderTe() : properties.meta().templateOrderEn();

        String details = formatOrderDetails(order, detailsNote, isTe);
        Map<String, Object> payload;
        if (properties.meta().useTemplatesForAlerts()) {
            payload = whatsAppClient.buildTemplatePayload(
                    order.getCustomerPhone(),
                    templateName,
                    langCode,
                    List.of(order.getCustomerName(), order.getOrderNo(), order.getStatus().name(), details)
            );
        } else {
            String text = isTe
                    ? "నమస్కారం *" + order.getCustomerName() + "*,\nమీ ఆర్డర్ *#" + order.getOrderNo() + "* అప్‌డేట్:\n• స్థితి: *" + order.getStatus().name() + "*\n• వివరాలు: " + details + "\n\nలైవ్ ట్రాకింగ్ కోసం *TRACK* అని పంపండి."
                    : "Hello *" + order.getCustomerName() + "*,\nUpdate for your NutriRich Order *#" + order.getOrderNo() + "*:\n• Status: *" + order.getStatus().name() + "*\n• Details: " + details + "\n\nReply *TRACK* anytime for live status.";
            payload = Map.of(
                    "messaging_product", "whatsapp",
                    "to", order.getCustomerPhone(),
                    "type", "text",
                    "text", Map.of("body", text)
            );
        }
        enqueue(eventKey, "CUSTOMER", order.getCustomerPhone(), templateName, langCode, payload);
    }

    @Transactional
    public void enqueueEmployeeCustomerUpdate(
            String eventKey,
            String deskName,
            String crmUserId,
            String customerName,
            String customerPhone,
            String updateSummary,
            String actionNeeded
    ) {
        Set<String> targetPhones = resolveEmployeePhones(deskName, crmUserId, false);
        sendEmployeeAlertToPhones(eventKey, deskName, targetPhones, customerName, customerPhone, updateSummary, actionNeeded);
    }

    @Transactional
    public void enqueueManagerEscalation(
            String eventKey,
            String deskName,
            String customerName,
            String customerPhone,
            String updateSummary,
            String actionNeeded
    ) {
        Set<String> targetPhones = resolveEmployeePhones(deskName, null, true);
        sendEmployeeAlertToPhones(eventKey, deskName, targetPhones, customerName, customerPhone, updateSummary, actionNeeded);
    }

    private void sendEmployeeAlertToPhones(
            String eventKey,
            String deskName,
            Set<String> targetPhones,
            String customerName,
            String customerPhone,
            String updateSummary,
            String actionNeeded
    ) {
        if (targetPhones.isEmpty()) {
            log.warn("No active employee or fallback SALES_REP_PHONE configured for desk {}", deskName);
            return;
        }

        String templateName = properties.meta().templateEmployeeUpdate();
        String safeDesk = deskName == null || deskName.isBlank() ? "Central Dispatch Desk" : deskName;

        for (String phone : targetPhones) {
            Map<String, Object> payload;
            if (properties.meta().useTemplatesForAlerts()) {
                payload = whatsAppClient.buildTemplatePayload(
                        phone,
                        templateName,
                        "en",
                        List.of(safeDesk, customerName, customerPhone, updateSummary, actionNeeded)
                );
            } else {
                String body = "*Vishva Agrovet Alert (" + safeDesk + ")*\n"
                        + "Customer: " + customerName + " (" + customerPhone + ")\n"
                        + "Update: " + updateSummary + "\n"
                        + "Action: " + actionNeeded;
                payload = Map.of(
                        "messaging_product", "whatsapp",
                        "to", phone,
                        "type", "interactive",
                        "interactive", Map.of(
                                "type", "button",
                                "body", Map.of("text", body),
                                "action", Map.of("buttons", List.of(
                                        Map.of("type", "reply", "reply", Map.of("id", "emp_status:CONTACTED:" + customerPhone, "title", "Mark Contacted")),
                                        Map.of("type", "reply", "reply", Map.of("id", "emp_status:QUOTED:" + customerPhone, "title", "Mark Quoted")),
                                        Map.of("type", "reply", "reply", Map.of("id", "emp_status:CONVERTED:" + customerPhone, "title", "Mark Converted"))
                                ))
                        )
                );
            }
            enqueue(eventKey + ":" + phone, "EMPLOYEE", phone, templateName, "en", payload);
        }
    }

    private Set<String> resolveEmployeePhones(String deskName, String crmUserId, boolean managersOnly) {
        Set<String> phones = new LinkedHashSet<>();
        if (managersOnly) {
            for (Employee emp : employeeRepository.findByRoleAndActiveTrue("DESK_MANAGER")) {
                if (deskName == null || deskName.equalsIgnoreCase(emp.getAssignedDesk())) {
                    phones.add(emp.getPhone());
                }
            }
            if (phones.isEmpty()) {
                for (Employee emp : employeeRepository.findByRoleAndActiveTrue("ADMIN")) {
                    phones.add(emp.getPhone());
                }
            }
        }
        if (phones.isEmpty() && crmUserId != null && !crmUserId.isBlank()) {
            employeeRepository.findByCrmUserIdAndActiveTrue(crmUserId.trim())
                    .ifPresent(emp -> phones.add(emp.getPhone()));
        }
        if (phones.isEmpty() && deskName != null && !deskName.isBlank()) {
            for (Employee emp : employeeRepository.findByAssignedDeskIgnoreCaseAndActiveTrue(deskName.trim())) {
                phones.add(emp.getPhone());
            }
        }
        if (phones.isEmpty() && properties.salesRepPhone() != null && !properties.salesRepPhone().isBlank()) {
            phones.add(properties.salesRepPhone().trim());
        }
        return phones;
    }

    private String formatOrderDetails(CustomerOrder order, String detailsNote, boolean isTe) {
        StringBuilder sb = new StringBuilder(order.getProductSummary());
        if (order.getVehicleNo() != null && !order.getVehicleNo().isBlank()) {
            sb.append(isTe ? " | వాహనం: " : " | Vehicle: ").append(order.getVehicleNo());
        }
        if (order.getLrNumber() != null && !order.getLrNumber().isBlank()) {
            sb.append(" | LR: ").append(order.getLrNumber());
        }
        if (order.getEtaText() != null && !order.getEtaText().isBlank()) {
            sb.append(" | ETA: ").append(order.getEtaText());
        }
        if (detailsNote != null && !detailsNote.isBlank()) {
            sb.append(" | ").append(detailsNote.trim());
        }
        if (order.getTrackingUrl() != null && !order.getTrackingUrl().isBlank()) {
            sb.append(" | ").append(order.getTrackingUrl().trim());
        }
        return sb.toString();
    }
}
