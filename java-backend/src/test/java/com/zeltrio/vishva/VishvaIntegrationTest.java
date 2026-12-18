package com.zeltrio.vishva;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeltrio.vishva.model.*;
import com.zeltrio.vishva.repository.*;
import com.zeltrio.vishva.service.MetaWhatsAppClient;
import com.zeltrio.vishva.service.OutboxDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private CustomerOrderRepository orderRepository;

    @Autowired
    private NotificationOutboxRepository outboxRepository;

    @Autowired
    private WhatsappDeliveryLogRepository deliveryLogRepository;

    @Autowired
    private LeadRepository leadRepository;

    @Autowired
    private OutboxDispatcher outboxDispatcher;

    @MockitoBean
    private MetaWhatsAppClient whatsAppClient;

    @BeforeEach
    void setup() {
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
    void crmEndpointsRequireValidSecret() throws Exception {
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

        outboxDispatcher.dispatchPending();

        assertThat(outboxRepository.countByStatus(OutboxStatus.SENT)).isEqualTo(1);
        assertThat(deliveryLogRepository.findByWamid("wamid.test.123")).isPresent();
    }

    @Test
    void orderSyncDeduplicatesAndCustomerCanTrackOnWhatsApp() throws Exception {
        String orderJson = """
                {
                  "orderNo": "ORD-2026-01",
                  "customerPhone": "919811112222",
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

        // Duplicate sync with unchanged fields must not enqueue a second alert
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

        // Wait briefly for virtual thread processing
        Thread.sleep(400);
        Lead updated = leadRepository.findByPhone("919844445555").orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(LeadStatus.QUOTED);
    }
}
