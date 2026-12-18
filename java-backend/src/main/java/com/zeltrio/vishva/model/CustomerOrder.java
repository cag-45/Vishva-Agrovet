package com.zeltrio.vishva.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "orders")
public class CustomerOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_no", nullable = false, unique = true, length = 64)
    private String orderNo;

    @Column(name = "crm_order_id", length = 80)
    private String crmOrderId;

    @Column(name = "customer_phone", nullable = false, length = 32)
    private String customerPhone;

    @Column(name = "customer_name", nullable = false, length = 160)
    private String customerName;

    @Column(nullable = false, length = 8)
    private String language = "EN";

    @Column(name = "product_summary", nullable = false, length = 200)
    private String productSummary;

    @Column(name = "quantity_label", length = 120)
    private String quantityLabel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrderStatus status = OrderStatus.CONFIRMED;

    @Column(name = "vehicle_no", length = 40)
    private String vehicleNo;

    @Column(name = "driver_phone", length = 32)
    private String driverPhone;

    @Column(name = "lr_number", length = 64)
    private String lrNumber;

    @Column(name = "tracking_url", length = 500)
    private String trackingUrl;

    @Column(name = "eta_text", length = 120)
    private String etaText;

    @Column(name = "assigned_desk", length = 80)
    private String assignedDesk;

    @Column(name = "assigned_employee_id")
    private Long assignedEmployeeId;

    @Column(name = "last_event_hash", length = 64)
    private String lastEventHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public String getCrmOrderId() { return crmOrderId; }
    public void setCrmOrderId(String crmOrderId) { this.crmOrderId = crmOrderId; }
    public String getCustomerPhone() { return customerPhone; }
    public void setCustomerPhone(String customerPhone) { this.customerPhone = customerPhone; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public String getProductSummary() { return productSummary; }
    public void setProductSummary(String productSummary) { this.productSummary = productSummary; }
    public String getQuantityLabel() { return quantityLabel; }
    public void setQuantityLabel(String quantityLabel) { this.quantityLabel = quantityLabel; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public String getVehicleNo() { return vehicleNo; }
    public void setVehicleNo(String vehicleNo) { this.vehicleNo = vehicleNo; }
    public String getDriverPhone() { return driverPhone; }
    public void setDriverPhone(String driverPhone) { this.driverPhone = driverPhone; }
    public String getLrNumber() { return lrNumber; }
    public void setLrNumber(String lrNumber) { this.lrNumber = lrNumber; }
    public String getTrackingUrl() { return trackingUrl; }
    public void setTrackingUrl(String trackingUrl) { this.trackingUrl = trackingUrl; }
    public String getEtaText() { return etaText; }
    public void setEtaText(String etaText) { this.etaText = etaText; }
    public String getAssignedDesk() { return assignedDesk; }
    public void setAssignedDesk(String assignedDesk) { this.assignedDesk = assignedDesk; }
    public Long getAssignedEmployeeId() { return assignedEmployeeId; }
    public void setAssignedEmployeeId(Long assignedEmployeeId) { this.assignedEmployeeId = assignedEmployeeId; }
    public String getLastEventHash() { return lastEventHash; }
    public void setLastEventHash(String lastEventHash) { this.lastEventHash = lastEventHash; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
