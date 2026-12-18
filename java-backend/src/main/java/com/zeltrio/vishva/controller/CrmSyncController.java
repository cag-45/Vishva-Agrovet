package com.zeltrio.vishva.controller;

import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.crm.CrmSyncService;
import com.zeltrio.vishva.model.CustomerOrder;
import com.zeltrio.vishva.model.Employee;
import com.zeltrio.vishva.model.OrderTrackingEvent;
import com.zeltrio.vishva.model.OutboxStatus;
import com.zeltrio.vishva.repository.CustomerOrderRepository;
import com.zeltrio.vishva.repository.NotificationOutboxRepository;
import com.zeltrio.vishva.repository.OrderTrackingEventRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/**
 * Authenticated integration endpoints for Vishva Agrovet's CRM/ERP and admin automation tools.
 */
@RestController
@RequestMapping("/api/crm")
public class CrmSyncController {

    private final VishvaProperties properties;
    private final CrmSyncService crmSyncService;
    private final CustomerOrderRepository orderRepository;
    private final OrderTrackingEventRepository trackingEventRepository;
    private final NotificationOutboxRepository outboxRepository;

    public CrmSyncController(
            VishvaProperties properties,
            CrmSyncService crmSyncService,
            CustomerOrderRepository orderRepository,
            OrderTrackingEventRepository trackingEventRepository,
            NotificationOutboxRepository outboxRepository
    ) {
        this.properties = properties;
        this.crmSyncService = crmSyncService;
        this.orderRepository = orderRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.outboxRepository = outboxRepository;
    }

    @PostMapping("/orders/sync")
    public ResponseEntity<?> syncOrder(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @Valid @RequestBody CrmSyncService.OrderSyncRequest req
    ) {
        if (!isAuthorized(secret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        CustomerOrder saved = crmSyncService.syncOrderAndNotify(req);
        return ResponseEntity.ok(Map.of("ok", true, "orderNo", saved.getOrderNo(), "status", saved.getStatus().name()));
    }

    @PostMapping("/events")
    public ResponseEntity<?> ingestCustomerEvent(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @Valid @RequestBody CrmSyncService.CustomerEventRequest req
    ) {
        if (!isAuthorized(secret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        crmSyncService.handleCustomerUpdateEvent(req);
        return ResponseEntity.ok(Map.of("ok", true, "eventId", req.eventId()));
    }

    @PostMapping("/employees")
    public ResponseEntity<?> upsertEmployee(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @Valid @RequestBody CrmSyncService.EmployeeUpsertRequest req
    ) {
        if (!isAuthorized(secret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        Employee saved = crmSyncService.upsertEmployee(req);
        return ResponseEntity.ok(Map.of("ok", true, "id", saved.getId(), "desk", saved.getAssignedDesk()));
    }

    @GetMapping("/orders/{orderNo}")
    public ResponseEntity<?> getOrderTracking(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret,
            @PathVariable String orderNo
    ) {
        if (!isAuthorized(secret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        return orderRepository.findByOrderNoIgnoreCase(orderNo)
                .<ResponseEntity<?>>map(order -> {
                    List<OrderTrackingEvent> events = trackingEventRepository.findByOrderIdOrderByEventTimeDesc(order.getId());
                    return ResponseEntity.ok(Map.of("order", order, "events", events));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Order not found")));
    }

    @GetMapping("/outbox/stats")
    public ResponseEntity<?> outboxStats(
            @RequestHeader(name = "X-CRM-Secret", required = false) String secret
    ) {
        if (!isAuthorized(secret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        return ResponseEntity.ok(Map.of(
                "pending", outboxRepository.countByStatus(OutboxStatus.PENDING),
                "sent", outboxRepository.countByStatus(OutboxStatus.SENT),
                "failed", outboxRepository.countByStatus(OutboxStatus.FAILED),
                "dead", outboxRepository.countByStatus(OutboxStatus.DEAD)
        ));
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
}
