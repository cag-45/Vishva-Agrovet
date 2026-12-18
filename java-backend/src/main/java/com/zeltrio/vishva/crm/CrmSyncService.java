package com.zeltrio.vishva.crm;

import com.zeltrio.vishva.model.*;
import com.zeltrio.vishva.repository.CustomerOrderRepository;
import com.zeltrio.vishva.repository.EmployeeRepository;
import com.zeltrio.vishva.repository.LeadRepository;
import com.zeltrio.vishva.repository.OrderTrackingEventRepository;
import com.zeltrio.vishva.security.PhoneNormalizer;
import com.zeltrio.vishva.security.PiiMasker;
import com.zeltrio.vishva.service.AuditService;
import com.zeltrio.vishva.service.NotificationOutboxService;
import com.zeltrio.vishva.service.RegionalDeskRouter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Processes inbound updates from Vishva Agrovet's CRM/ERP into orders, tracking timelines, and WhatsApp alerts.
 */
@Service
public class CrmSyncService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    public record OrderSyncRequest(
            @NotBlank String orderNo,
            String crmOrderId,
            @NotBlank String customerPhone,
            @NotBlank String customerName,
            String language,
            @NotBlank String productSummary,
            String quantityLabel,
            @NotNull OrderStatus status,
            String vehicleNo,
            String driverPhone,
            String lrNumber,
            String trackingUrl,
            String etaText,
            String district,
            String assignedDesk,
            String crmUserId,
            String locationNote,
            String detailsNote
    ) {}

    public record CustomerEventRequest(
            @NotBlank String eventId,
            @NotBlank String customerPhone,
            @NotBlank String customerName,
            String district,
            String assignedDesk,
            String crmUserId,
            @NotBlank String updateSummary,
            String actionNeeded,
            String newLeadStatus
    ) {}

    public record EmployeeUpsertRequest(
            @NotBlank String name,
            @NotBlank String phone,
            String role,
            @NotBlank String assignedDesk,
            String crmUserId,
            Boolean active
    ) {}

    private final CustomerOrderRepository orderRepository;
    private final OrderTrackingEventRepository trackingEventRepository;
    private final EmployeeRepository employeeRepository;
    private final LeadRepository leadRepository;
    private final NotificationOutboxService outboxService;
    private final RegionalDeskRouter deskRouter;
    private final AuditService auditService;

    public CrmSyncService(
            CustomerOrderRepository orderRepository,
            OrderTrackingEventRepository trackingEventRepository,
            EmployeeRepository employeeRepository,
            LeadRepository leadRepository,
            NotificationOutboxService outboxService,
            RegionalDeskRouter deskRouter,
            AuditService auditService
    ) {
        this.orderRepository = orderRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.employeeRepository = employeeRepository;
        this.leadRepository = leadRepository;
        this.outboxService = outboxService;
        this.deskRouter = deskRouter;
        this.auditService = auditService;
    }

    @Transactional
    public CustomerOrder syncOrderAndNotify(@Valid OrderSyncRequest req) {
        String desk = (req.assignedDesk() != null && !req.assignedDesk().isBlank())
                ? req.assignedDesk().trim()
                : deskRouter.route(req.district());

        String normalizedPhone = PhoneNormalizer.normalize(req.customerPhone());
        CustomerOrder order = orderRepository.findByOrderNoIgnoreCase(req.orderNo().trim())
                .orElseGet(CustomerOrder::new);
        order.setOrderNo(req.orderNo().trim());
        order.setCrmOrderId(req.crmOrderId());
        order.setCustomerPhone(normalizedPhone);
        order.setCustomerName(req.customerName().trim());
        order.setLanguage(req.language() != null && !req.language().isBlank() ? req.language().trim().toUpperCase() : "EN");
        order.setProductSummary(req.productSummary().trim());
        order.setQuantityLabel(req.quantityLabel());
        order.setStatus(req.status());
        order.setVehicleNo(req.vehicleNo());
        order.setDriverPhone(req.driverPhone());
        order.setLrNumber(req.lrNumber());
        order.setTrackingUrl(req.trackingUrl());
        order.setEtaText(req.etaText());
        order.setAssignedDesk(desk);

        String eventHash = computeHash(
                req.status().name(), req.vehicleNo(), req.lrNumber(),
                req.etaText(), req.locationNote(), req.detailsNote()
        );

        boolean changed = !Objects.equals(order.getLastEventHash(), eventHash);
        order.setLastEventHash(eventHash);
        CustomerOrder saved = orderRepository.save(order);

        if (changed) {
            OrderTrackingEvent event = new OrderTrackingEvent();
            event.setOrderId(saved.getId());
            event.setStatus(saved.getStatus());
            event.setLocationNote(req.locationNote());
            event.setDetails(req.detailsNote());
            event.setSource("CRM");
            trackingEventRepository.save(event);

            String outboxKey = "order:" + saved.getOrderNo() + ":" + eventHash;
            outboxService.enqueueCustomerOrderUpdate(saved, req.detailsNote(), outboxKey);
            auditService.record(
                    "CRM_API",
                    "ORDER_SYNCED",
                    "ORDER",
                    saved.getOrderNo(),
                    "Status=" + saved.getStatus().name() + " customer=" + PiiMasker.maskPhone(saved.getCustomerPhone())
            );

            if (saved.getStatus() == OrderStatus.DELAYED || saved.getStatus() == OrderStatus.CANCELLED) {
                outboxService.enqueueEmployeeCustomerUpdate(
                        "emp-order:" + saved.getOrderNo() + ":" + eventHash,
                        desk,
                        req.crmUserId(),
                        saved.getCustomerName(),
                        saved.getCustomerPhone(),
                        "Order #" + saved.getOrderNo() + " is " + saved.getStatus().name(),
                        req.detailsNote() != null ? req.detailsNote() : "Coordinate with dispatch/customer"
                );
            }
        }

        return saved;
    }

    @Transactional
    public void handleCustomerUpdateEvent(@Valid CustomerEventRequest req) {
        String normalizedPhone = PhoneNormalizer.normalize(req.customerPhone());
        String desk = (req.assignedDesk() != null && !req.assignedDesk().isBlank())
                ? req.assignedDesk().trim()
                : deskRouter.route(req.district());

        if (req.newLeadStatus() != null && !req.newLeadStatus().isBlank()) {
            LeadStatus parsed = parseLeadStatus(req.newLeadStatus());
            if (parsed != null) {
                leadRepository.findByPhone(normalizedPhone).ifPresent(lead -> {
                    lead.setStatus(parsed);
                    leadRepository.save(lead);
                });
            }
        }

        String action = (req.actionNeeded() == null || req.actionNeeded().isBlank())
                ? "Review update in CRM"
                : req.actionNeeded().trim();

        outboxService.enqueueEmployeeCustomerUpdate(
                "crm-evt:" + req.eventId().trim(),
                desk,
                req.crmUserId(),
                req.customerName().trim(),
                normalizedPhone,
                req.updateSummary().trim(),
                action
        );
        auditService.record(
                "CRM_API",
                "CUSTOMER_EVENT_INGESTED",
                "LEAD",
                PiiMasker.maskPhone(normalizedPhone),
                "Event=" + req.eventId() + " desk=" + desk
        );
    }

    @Transactional
    public Employee upsertEmployee(@Valid EmployeeUpsertRequest req) {
        String normalizedPhone = PhoneNormalizer.normalize(req.phone());
        Employee emp = employeeRepository.findByPhoneAndActiveTrue(normalizedPhone)
                .orElseGet(Employee::new);
        emp.setName(req.name().trim());
        emp.setPhone(normalizedPhone);
        emp.setRole(req.role() != null && !req.role().isBlank() ? req.role().trim().toUpperCase() : "REP");
        emp.setAssignedDesk(req.assignedDesk().trim());
        emp.setCrmUserId(req.crmUserId());
        emp.setActive(req.active() == null || req.active());
        Employee saved = employeeRepository.save(emp);
        auditService.record(
                "CRM_API",
                "EMPLOYEE_UPSERTED",
                "EMPLOYEE",
                PiiMasker.maskPhone(saved.getPhone()),
                "Role=" + saved.getRole() + " desk=" + saved.getAssignedDesk()
        );
        return saved;
    }

    private LeadStatus parseLeadStatus(String raw) {
        try {
            return LeadStatus.valueOf(raw.trim().toUpperCase().replace('-', '_'));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String computeHash(String... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (String p : parts) {
                md.update((p == null ? "" : p.trim()).getBytes(StandardCharsets.UTF_8));
                md.update((byte) '|');
            }
            return HexFormat.of().formatHex(md.digest()).substring(0, 24);
        } catch (Exception e) {
            return String.valueOf(LocalDate.now(IST));
        }
    }
}
