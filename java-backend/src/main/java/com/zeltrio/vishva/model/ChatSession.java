package com.zeltrio.vishva.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "chat_sessions")
public class ChatSession {

    @Id
    @Column(length = 32)
    private String phone;

    @Column(nullable = false, length = 32)
    private String step = "LANGUAGE";

    @Column(nullable = false, length = 8)
    private String lang = "en";

    @Column(name = "profile_name", length = 160)
    private String profileName;

    @Column(name = "product_id", length = 64)
    private String productId;

    @Column(name = "product_label", length = 160)
    private String productLabel;

    @Column(name = "customer_type", length = 64)
    private String customerType;

    @Column(length = 160)
    private String district;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getStep() { return step; }
    public void setStep(String step) { this.step = step; }
    public String getLang() { return lang; }
    public void setLang(String lang) { this.lang = lang; }
    public String getProfileName() { return profileName; }
    public void setProfileName(String profileName) { this.profileName = profileName; }
    public String getProductId() { return productId; }
    public void setProductId(String productId) { this.productId = productId; }
    public String getProductLabel() { return productLabel; }
    public void setProductLabel(String productLabel) { this.productLabel = productLabel; }
    public String getCustomerType() { return customerType; }
    public void setCustomerType(String customerType) { this.customerType = customerType; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
}
