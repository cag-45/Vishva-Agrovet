package com.zeltrio.vishva.controller;

import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.crm.CrmConnector;
import com.zeltrio.vishva.crm.CrmSyncService;
import com.zeltrio.vishva.model.*;
import com.zeltrio.vishva.repository.*;
import com.zeltrio.vishva.security.PhoneNormalizer;
import com.zeltrio.vishva.security.PiiMasker;
import com.zeltrio.vishva.security.SimpleRateLimiter;
import com.zeltrio.vishva.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/**
 * Authenticated integration & operations API for Vishva Agrovet's CRM/ERP, Tally bridge, and admin portals.
 * Every endpoint requires a valid X-CRM-Secret header (constant-time verified) and passes per-IP rate limits.
 */
@RestController
@RequestMapping("/api/crm")
public class CrmSyncController {

    public record LeadStatusUpdateRequest(@NotNull LeadStatus status, String updatedBy) {}

    private final VishvaProperties properties;
    private final CrmSyncService crmSyncService;
    private final CrmConnector crmConnector;
    private final LeadRepository leadRepository;
    private final EmployeeRepository employeeRepository;
    private final CustomerOrderRepository orderRepository;
    private final OrderTrackingEventRepository trackingEventRepository;
    private final NotificationOutboxRepository outboxRepository;
    private final AuditLogRepository auditLogRepository;
    private final AuditService auditService;
    private final SimpleRateLimiter rateLimiter;

    public CrmSyncController(
            VishvaProperties properties,
            CrmSyncService crmSyncService,
            CrmConnector crmConnector,
            LeadRepository leadRepository,
            EmployeeRepository employeeRepository,
            CustomerOrderRepository orderRepository,
            OrderTrackingEventRepository trackingEventRepository,
            NotificationOutboxRepository outboxRepository,
            AuditLogRepository auditLogRepository,
            AuditService auditService,
            SimpleRateLimiter rateLimiter
    ) {
        this.properties = properties;
        this.crmSyncService = crmSyncService;
        this.crmConnector = crmConnector;
        this.leadRepository = leadRepository;
        this.employeeRepository = employeeRepository;
        this.orderRepository = orderRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.outboxRepository = outboxRepository;
        this.auditLogRepository = auditLogRepository;
        this.auditService = auditService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/orders/sync")
    public ResponseEntity<?> syncOrder(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @Valid @RequestBody CrmSyncService.OrderSyncRequest req,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        CustomerOrder saved = crmSyncService.syncOrderAndNotify(req);
        return ResponseEntity.ok(Map.of("ok", true, "orderNo", saved.getOrderNo(), "status", saved.getStatus().name()));
    }

    @PostMapping("/events")
    public ResponseEntity<?> ingestCustomerEvent(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @Valid @RequestBody CrmSyncService.CustomerEventRequest req,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        crmSyncService.handleCustomerUpdateEvent(req);
        return ResponseEntity.ok(Map.of("ok", true, "eventId", req.eventId()));
    }

    @PostMapping("/employees")
    public ResponseEntity<?> upsertEmployee(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @Valid @RequestBody CrmSyncService.EmployeeUpsertRequest req,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        Employee saved = crmSyncService.upsertEmployee(req);
        return ResponseEntity.ok(Map.of("ok", true, "id", saved.getId(), "desk", saved.getAssignedDesk()));
    }

    @GetMapping("/employees")
    public ResponseEntity<?> listEmployees(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        return ResponseEntity.ok(Map.of("employees", employeeRepository.findAllByOrderByAssignedDeskAscNameAsc()));
    }

    @GetMapping("/leads")
    public ResponseEntity<?> listLeads(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        return ResponseEntity.ok(Map.of("leads", leadRepository.findAllByOrderByUpdatedAtDesc()));
    }

    @PatchMapping("/leads/{phone}/status")
    public ResponseEntity<?> updateLeadStatus(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @PathVariable String phone,
            @Valid @RequestBody LeadStatusUpdateRequest req,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        String normalized = PhoneNormalizer.normalize(phone);
        return leadRepository.findByPhone(normalized)
                .<ResponseEntity<?>>map(lead -> {
                    lead.setStatus(req.status());
                    leadRepository.save(lead);
                    String actor = req.updatedBy() != null && !req.updatedBy().isBlank() ? req.updatedBy() : "CRM_API";
                    crmConnector.pushLeadStatusChange(normalized, req.status(), actor);
                    auditService.record(actor, "LEAD_STATUS_UPDATED", "LEAD",
                            PiiMasker.maskPhone(normalized), "Status=" + req.status().name());
                    return ResponseEntity.ok(Map.of("ok", true, "phone", normalized, "status", lead.getStatus().name()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Lead not found")));
    }

    @GetMapping(value = "/leads/export.csv", produces = "text/csv; charset=UTF-8")
    public ResponseEntity<?> exportLeadsCsv(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;

        List<Lead> leads = leadRepository.findAllByOrderByUpdatedAtDesc();
        StringBuilder csv = new StringBuilder("\uFEFFphone,name,language,customer_type,product,district,assigned_desk,herd_or_acres,status,followup_due,followup_sent\n");
        for (Lead l : leads) {
            csv.append(csvSafe(l.getPhone())).append(',')
                    .append(csvSafe(l.getName())).append(',')
                    .append(csvSafe(l.getLanguage())).append(',')
                    .append(csvSafe(l.getCustomerType())).append(',')
                    .append(csvSafe(l.getProduct())).append(',')
                    .append(csvSafe(l.getDistrict())).append(',')
                    .append(csvSafe(l.getAssignedDesk())).append(',')
                    .append(csvSafe(l.getHerdOrAcres())).append(',')
                    .append(csvSafe(l.getStatus().name())).append(',')
                    .append(csvSafe(String.valueOf(l.getFollowupDue()))).append(',')
                    .append(csvSafe(l.isFollowupSent() ? "Yes" : "No")).append('\n');
        }
        auditService.record("CRM_API", "LEADS_CSV_EXPORTED", "LEAD", "ALL", "Count=" + leads.size());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"vishva-leads.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.toString());
    }

    @GetMapping("/orders")
    public ResponseEntity<?> listOrders(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        return ResponseEntity.ok(Map.of("orders", orderRepository.findAllByOrderByUpdatedAtDesc()));
    }

    @GetMapping("/orders/{orderNo}")
    public ResponseEntity<?> getOrderTracking(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @PathVariable String orderNo,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        return orderRepository.findByOrderNoIgnoreCase(orderNo)
                .<ResponseEntity<?>>map(order -> {
                    List<OrderTrackingEvent> events = trackingEventRepository.findByOrderIdOrderByEventTimeDesc(order.getId());
                    return ResponseEntity.ok(Map.of("order", order, "events", events));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Order not found")));
    }

    @GetMapping("/outbox/stats")
    public ResponseEntity<?> outboxStats(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        return ResponseEntity.ok(Map.of(
                "crmProvider", crmConnector.providerName(),
                "pending", outboxRepository.countByStatus(OutboxStatus.PENDING),
                "sent", outboxRepository.countByStatus(OutboxStatus.SENT),
                "failed", outboxRepository.countByStatus(OutboxStatus.FAILED),
                "dead", outboxRepository.countByStatus(OutboxStatus.DEAD)
        ));
    }

    @GetMapping("/audit")
    public ResponseEntity<?> recentAudit(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            HttpServletRequest httpReq
    ) {
        ResponseEntity<?> guard = checkAccess(secret, httpReq);
        if (guard != null) return guard;
        return ResponseEntity.ok(Map.of("entries", auditLogRepository.findTop50ByOrderByCreatedAtDesc()));
    }

    private ResponseEntity<?> checkAccess(String providedSecret, HttpServletRequest httpReq) {
        String ip = httpReq.getHeader("X-Forwarded-For");
        String key = "crm:" + (ip != null && !ip.isBlank() ? ip.split(",")[0].trim() : httpReq.getRemoteAddr());
        if (!rateLimiter.allow(key)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "Rate limit exceeded"));
        }
        if (!isAuthorized(providedSecret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        return null;
    }

    private boolean isAuthorized(String providedSecret) {
        String expected = properties.crm() != null ? properties.crm().webhookSecret() : null;
        if (expected == null || expected.isBlank() || providedSecret == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                providedSecret.getBytes(StandardCharsets.UTF_8)
        );
    }

    /**
     * Escapes quotes and neutralizes Excel CSV formula injection (=, +, -, @).
     */
    private String csvSafe(String raw) {
        String val = raw == null ? "" : raw;
        if (!val.isEmpty() && "=+-@\t\r".indexOf(val.charAt(0)) >= 0) {
            val = "'" + val;
        }
        return '"' + val.replace("\"", "\"\"") + '"';
    }
}
