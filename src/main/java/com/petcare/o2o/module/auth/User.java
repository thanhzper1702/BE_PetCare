package com.petcare.o2o.module.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;

@Entity
@Table(name = "users")
public class User {

    @Id
    private UUID id;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(nullable = false, unique = true, length = 180)
    private String email;

    @Column(nullable = false, length = 30)
    private String phone;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false, length = 20)
    private String role;

    @Column(name = "referral_code", nullable = false, unique = true, length = 40)
    private String referralCode;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "default_address", length = 400)
    private String defaultAddress;

    @Column(name = "notify_vaccine_email", nullable = false)
    private Boolean notifyVaccineEmail = true;

    @Column(name = "notify_promo_email", nullable = false)
    private Boolean notifyPromoEmail = true;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(name = "token_version", nullable = false)
    private Integer tokenVersion = 0;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (notifyVaccineEmail == null) {
            notifyVaccineEmail = true;
        }
        if (notifyPromoEmail == null) {
            notifyPromoEmail = true;
        }
        if (active == null) {
            active = true;
        }
        if (tokenVersion == null) {
            tokenVersion = 0;
        }
    }

    public Integer getTokenVersion() {
        return tokenVersion == null ? 0 : tokenVersion;
    }

    public void setTokenVersion(Integer tokenVersion) {
        this.tokenVersion = tokenVersion == null ? 0 : tokenVersion;
    }

    public void bumpTokenVersion() {
        this.tokenVersion = getTokenVersion() + 1;
    }

    public boolean verifyPassword(String rawPassword, PasswordEncoder encoder) {
        return rawPassword != null && encoder.matches(rawPassword, this.passwordHash);
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getReferralCode() {
        return referralCode;
    }

    public void setReferralCode(String referralCode) {
        this.referralCode = referralCode;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getDefaultAddress() {
        return defaultAddress;
    }

    public void setDefaultAddress(String defaultAddress) {
        this.defaultAddress = defaultAddress;
    }

    public Boolean getNotifyVaccineEmail() {
        return notifyVaccineEmail;
    }

    public void setNotifyVaccineEmail(Boolean notifyVaccineEmail) {
        this.notifyVaccineEmail = notifyVaccineEmail;
    }

    public Boolean getNotifyPromoEmail() {
        return notifyPromoEmail;
    }

    public void setNotifyPromoEmail(Boolean notifyPromoEmail) {
        this.notifyPromoEmail = notifyPromoEmail;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }
}
