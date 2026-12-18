package com.zeltrio.vishva.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "leads")
public class Lead {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String phone;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(nullable = false, length = 8)
    private String language = "EN";

    @Column(name = "customer_type", nullable = false, length = 64)
    private String customerType;

    @Column(nullable = false, length = 160)
    private String product;

    @Column(nullable = false, length = 160)
    private String district;

    @Column(name = "assigned_desk", nullable = false, length = 80)
    private String assignedDesk;

    @Column(name = "herd_or_acres", nullable = false, length = 160)
    private String herdOrAcres;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private LeadStatus status = LeadStatus.NEW;

    @Column(name = "followup_due", nullable = false)
    private LocalDate followupDue;

    @Column(name = "followup_sent", nullable = false)
    private boolean followupSent = false;

    @Column(name = "followup_sent_at")
    private LocalDateTime followupSentAt;

    @Column(name = "sla_escalated_at")
    private LocalDateTime slaEscalatedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public String getCustomerType() { return customerType; }
    public void setCustomerType(String customerType) { this.customerType = customerType; }
    public String getProduct() { return product; }
    public void setProduct(String product) { this.product = product; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getAssignedDesk() { return assignedDesk; }
    public void setAssignedDesk(String assignedDesk) { this.assignedDesk = assignedDesk; }
    public String getHerdOrAcres() { return herdOrAcres; }
    public void setHerdOrAcres(String herdOrAcres) { this.herdOrAcres = herdOrAcres; }
    public LeadStatus getStatus() { return status; }
    public void setStatus(LeadStatus status) { this.status = status; }
    public LocalDate getFollowupDue() { return followupDue; }
    public void setFollowupDue(LocalDate followupDue) { this.followupDue = followupDue; }
    public boolean isFollowupSent() { return followupSent; }
    public void setFollowupSent(boolean followupSent) { this.followupSent = followupSent; }
    public LocalDateTime getFollowupSentAt() { return followupSentAt; }
    public void setFollowupSentAt(LocalDateTime followupSentAt) { this.followupSentAt = followupSentAt; }
    public LocalDateTime getSlaEscalatedAt() { return slaEscalatedAt; }
    public void setSlaEscalatedAt(LocalDateTime slaEscalatedAt) { this.slaEscalatedAt = slaEscalatedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
