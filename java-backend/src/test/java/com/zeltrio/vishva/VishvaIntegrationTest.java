package com.zeltrio.vishva;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.model.*;
import com.zeltrio.vishva.repository.*;
import com.zeltrio.vishva.scheduler.SlaEscalationScheduler;
import com.zeltrio.vishva.security.PhoneNormalizer;
import com.zeltrio.vishva.security.StartupSecurityValidator;
import com.zeltrio.vishva.service.MetaSignatureVerifier;
import com.zeltrio.vishva.service.MetaWhatsAppClient;
import com.zeltrio.vishva.service.OutboxDispatcher;
import com.zeltrio.vishva.service.WebhookIngestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VishvaIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private CustomerOrderRepository orderRepository;
    @Autowired private NotificationOutboxRepository outboxRepository;
    @Autowired private WhatsappDeliveryLogRepository deliveryLogRepository;
    @Autowired private LeadRepository leadRepository;
    @Autowired private InboundWebhookEventRepository inboundEventRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private OutboxDispatcher outboxDispatcher;
    @Autowired private SlaEscalationScheduler slaEscalationScheduler;
    @Autowired private WebhookIngestionService webhookIngestionService;

    @MockitoBean
    private MetaWhatsAppClient whatsAppClient;

    @BeforeEach
    void setup() {
        auditLogRepository.deleteAll();
        inboundEventRepository.deleteAll();
        deliveryLogRepository.deleteAll();
        outboxRepository.deleteAll();
        orderRepository.deleteAll();
        employeeRepository.deleteAll();
        leadRepository.deleteAll();

        when(whatsAppClient.sendPayload(anyMap())).thenReturn(true);
        when(whatsAppClient.sendPayloadDetailed(anyMap()))
                .thenReturn(new MetaWhatsAppClient.SendResult(true, "wamid.test.123", null));
    }

    @Test
    void crmEndpointsRequireValidSecretAndHealthChecksDb() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.db").value("up"));

        mockMvc.perform(get("/api/crm/outbox/stats"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/crm/outbox/stats")
                        .header("X-CRM-Secret", "wrong-secret"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/crm/outbox/stats")
                        .header("X-CRM-Secret", "test-crm-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(0));
    }

    @Test
    void employeeNotificationAndOutboxDispatchWorkEndToEnd() throws Exception {
        String empJson = """
                {
                  "name": "Ravi Nizamabad",
                  "phone": "919900001111",
                  "role": "REP",
                  "assignedDesk": "Nizamabad Plant Desk",
                  "crmUserId": "CRM-EMP-1"
                }
                """;

        mockMvc.perform(post("/api/crm/employees")
                        .header("X-CRM-Secret", "test-crm-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(empJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desk").value("Nizamabad Plant Desk"));

        String eventJson = """
                {
                  "eventId": "EVT-101",
                  "customerPhone": "919876543210",
                  "customerName": "Ramesh Dairy",
                  "district": "Nizamabad",
                  "crmUserId": "CRM-EMP-1",
                  "updateSummary": "Requested 20 MT silage quote",
                  "actionNeeded": "Call today"
                }
                """;

        mockMvc.perform(post("/api/crm/events")
                        .header("X-CRM-Secret", "test-crm-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventJson))
                .andExpect(status().isOk());

        assertThat(outboxRepository.countByStatus(OutboxStatus.PENDING)).isEqualTo(1);
        NotificationOutbox queuedAlert = outboxRepository.findAll().get(0);
        assertThat(queuedAlert.getPayloadJson()).contains("emp_status:QUOTED:919876543210");

        outboxDispatcher.dispatchPending();

        assertThat(outboxRepository.countByStatus(OutboxStatus.SENT)).isEqualTo(1);
        assertThat(deliveryLogRepository.findByWamid("wamid.test.123")).isPresent();

        mockMvc.perform(get("/api/crm/audit")
                        .header("X-CRM-Secret", "test-crm-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries").isNotEmpty());
    }

    @Test
    void orderSyncDeduplicatesAndCustomerCanTrackOnWhatsApp() throws Exception {
        String orderJson = """
                {
                  "orderNo": "ORD-2026-01",
                  "customerPhone": "+91 98111-12222",
                  "customerName": "Sri Sai Dairy",
                  "language": "EN",
                  "productSummary": "NutriRich Maize Silage 400kg",
                  "quantityLabel": "12 Bales",
                  "status": "DISPATCHED",
                  "vehicleNo": "TS16AB4567",
                  "lrNumber": "LR-8891",
                  "etaText": "Today 6:00 PM",
                  "district": "Karimnagar"
                }
                """;

        mockMvc.perform(post("/api/crm/orders/sync")
                        .header("X-CRM-Secret", "test-crm-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPATCHED"));

        mockMvc.perform(post("/api/crm/orders/sync")
                        .header("X-CRM-Secret", "test-crm-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson))
                .andExpect(status().isOk());

        assertThat(outboxRepository.countByStatus(OutboxStatus.PENDING)).isEqualTo(1);

        String waWebhook = """
                {
                  "entry": [{
                    "changes": [{
                      "value": {
                        "contacts": [{"profile": {"name": "Sri Sai Dairy"}}],
                        "messages": [{
                          "id": "wamid.in.track.1",
                          "from": "919811112222",
                          "type": "text",
                          "text": {"body": "track"}
                        }]
                      }
                    }]
                  }]
                }
                """;

        mockMvc.perform(post("/webhook/vishva-wa")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(waWebhook))
                .andExpect(status().isOk());

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(whatsAppClient, timeout(2000).atLeastOnce()).sendPayload(captor.capture());

        String serialized = objectMapper.writeValueAsString(captor.getValue());
        assertThat(serialized).contains("ORD-2026-01").contains("TS16AB4567").contains("LR-8891");
    }

    @Test
    void employeeCanUpdateLeadStatusFromWhatsApp() throws Exception {
        Employee emp = new Employee();
        emp.setName("Suresh");
        emp.setPhone("919955556666");
        emp.setAssignedDesk("Nizamabad Plant Desk");
        employeeRepository.save(emp);

        Lead lead = new Lead();
        lead.setPhone("919844445555");
        lead.setName("Lakshmi Farms");
        lead.setLanguage("EN");
        lead.setCustomerType("Dairy Farmer");
        lead.setProduct("NutriRich Silage");
        lead.setDistrict("Nizamabad");
        lead.setAssignedDesk("Nizamabad Plant Desk");
        lead.setHerdOrAcres("20 Buffaloes");
        lead.setStatus(LeadStatus.NEW);
        lead.setFollowupDue(LocalDate.now().plusDays(7));
        leadRepository.save(lead);

        String waWebhook = """
                {
                  "entry": [{
                    "changes": [{
                      "value": {
                        "contacts": [{"profile": {"name": "Suresh"}}],
                        "messages": [{
                          "id": "wamid.in.emp.1",
                          "from": "919955556666",
                          "type": "text",
                          "text": {"body": "STATUS 919844445555 QUOTED"}
                        }]
                      }
                    }]
                  }]
                }
                """;

        mockMvc.perform(post("/webhook/vishva-wa")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(waWebhook))
                .andExpect(status().isOk());

        Thread.sleep(400);
        Lead updated = leadRepository.findByPhone("919844445555").orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(LeadStatus.QUOTED);
        assertThat(auditLogRepository.findTop50ByOrderByCreatedAtDesc())
                .anyMatch(a -> "EMP_WHATSAPP_STATUS_UPDATE".equals(a.getAction()));
    }

    @Test
    void strictModeSignatureVerificationAndStartupValidationWork() throws Exception {
        VishvaProperties missingSecretProps = new VishvaProperties(
                new VishvaProperties.MetaProperties("123", "tok", "ver", "", "v21.0", "t1", "t2", "t3", "t4", "t5", true),
                new VishvaProperties.CrmProperties("local", "", "", "", false),
                new VishvaProperties.SecurityProperties(true, 180),
                "", 7, 2
        );

        MetaSignatureVerifier verifierMissing = new MetaSignatureVerifier(missingSecretProps);
        byte[] payload = "{\"test\":1}".getBytes(StandardCharsets.UTF_8);
        assertThat(verifierMissing.isValid(payload, null)).isFalse();

        StartupSecurityValidator validator = new StartupSecurityValidator(missingSecretProps);
        assertThatThrownBy(() -> validator.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class);

        String secret = "super-strong-meta-secret";
        VishvaProperties validProps = new VishvaProperties(
                new VishvaProperties.MetaProperties("123", "tok", "ver", secret, "v21.0", "t1", "t2", "t3", "t4", "t5", true),
                new VishvaProperties.CrmProperties("local", "", "", "strong-crm-secret", false),
                new VishvaProperties.SecurityProperties(true, 180),
                "", 7, 2
        );
        MetaSignatureVerifier verifier = new MetaSignatureVerifier(validProps);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload));
        assertThat(verifier.isValid(payload, sig)).isTrue();
        assertThat(verifier.isValid(payload, "sha256=deadbeef")).isFalse();
    }

    @Test
    void failedInboundWebhookEventIsRecoveredWithoutDataLoss() throws Exception {
        String payload = """
                {
                  "entry": [{
                    "changes": [{
                      "value": {
                        "contacts": [{"profile": {"name": "Recovery Farmer"}}],
                        "messages": [{
                          "id": "wamid.recover.1",
                          "from": "919700001111",
                          "type": "text",
                          "text": {"body": "Hi"}
                        }]
                      }
                    }]
                  }]
                }
                """;
        InboundWebhookEvent evt = new InboundWebhookEvent();
        evt.setEventHash(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(payload.getBytes(StandardCharsets.UTF_8))));
        evt.setPayloadJson(payload);
        evt.setStatus("FAILED");
        evt.setAttempts(1);
        ReflectionTestUtils.setField(evt, "receivedAt", LocalDateTime.now().minusMinutes(2));
        inboundEventRepository.save(evt);

        webhookIngestionService.recoverUnprocessedEvents();

        InboundWebhookEvent recovered = inboundEventRepository.findById(evt.getId()).orElseThrow();
        assertThat(recovered.getStatus()).isEqualTo("PROCESSED");
        assertThat(recovered.getProcessedAt()).isNotNull();
    }

    @Test
    void slaEscalationNotifiesDeskManagerOnceAndAudits() {
        Employee manager = new Employee();
        manager.setName("Anand Manager");
        manager.setPhone("919988887777");
        manager.setRole("DESK_MANAGER");
        manager.setAssignedDesk("Andhra Pradesh Desk");
        employeeRepository.save(manager);

        Lead oldLead = new Lead();
        oldLead.setPhone("919822223333");
        oldLead.setName("Guntur Agro");
        oldLead.setLanguage("EN");
        oldLead.setCustomerType("Prospective Dealer");
        oldLead.setProduct("Dealership");
        oldLead.setDistrict("Guntur");
        oldLead.setAssignedDesk("Andhra Pradesh Desk");
        oldLead.setHerdOrAcres("20 MT");
        oldLead.setStatus(LeadStatus.NEW);
        oldLead.setFollowupDue(LocalDate.now().plusDays(7));
        ReflectionTestUtils.setField(oldLead, "createdAt", LocalDateTime.now().minusHours(4));
        leadRepository.save(oldLead);

        slaEscalationScheduler.escalateOverdueNewLeads();
        slaEscalationScheduler.escalateOverdueNewLeads();

        assertThat(outboxRepository.countByStatus(OutboxStatus.PENDING)).isEqualTo(1);
        Lead escalated = leadRepository.findByPhone("919822223333").orElseThrow();
        assertThat(escalated.getSlaEscalatedAt()).isNotNull();
        assertThat(auditLogRepository.findTop50ByOrderByCreatedAtDesc())
                .anyMatch(a -> "SLA_ESCALATED".equals(a.getAction()));
    }

    @Test
    void phoneNormalizerAndAdminLeadsExportWorkSafely() throws Exception {
        assertThat(PhoneNormalizer.normalize("+91 98765-43210")).isEqualTo("919876543210");
        assertThat(PhoneNormalizer.normalize("09876543210")).isEqualTo("919876543210");

        Lead lead = new Lead();
        lead.setPhone("919833334444");
        lead.setName("=SUM(A1)");
        lead.setLanguage("EN");
        lead.setCustomerType("Dairy Farmer");
        lead.setProduct("NutriRich Silage");
        lead.setDistrict("Medak");
        lead.setAssignedDesk("Hyderabad Kondapur HO");
        lead.setHerdOrAcres("10 Cows");
        lead.setStatus(LeadStatus.NEW);
        lead.setFollowupDue(LocalDate.now().plusDays(7));
        leadRepository.save(lead);

        mockMvc.perform(get("/api/crm/leads")
                        .header("X-CRM-Secret", "test-crm-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leads[0].phone").value("919833334444"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/crm/leads/9833334444/status")
                        .header("X-CRM-Secret", "test-crm-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONVERTED\",\"updatedBy\":\"Manager\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONVERTED"));

        String csv = mockMvc.perform(get("/api/crm/leads/export.csv")
                        .header("X-CRM-Secret", "test-crm-secret"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(csv).contains("\"'=SUM(A1)\"");
    }
}
