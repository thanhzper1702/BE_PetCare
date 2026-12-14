package com.petcare.o2o.module.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "bookings")
public class Booking {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    @Column(name = "slot_id", nullable = false)
    private UUID slotId;

    @Column(name = "service_id", nullable = false)
    private UUID serviceId;

    @Column(name = "pet_id", nullable = false)
    private UUID petId;

    @Column(name = "booking_date", nullable = false)
    private LocalDate bookingDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "pet_name_snapshot", nullable = false, length = 120)
    private String petNameSnapshot;

    @Column(name = "service_price_snapshot", nullable = false, precision = 14, scale = 2)
    private BigDecimal servicePriceSnapshot;

    @Column(length = 500)
    private String notes;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(name = "qr_token", nullable = false, unique = true, length = 200)
    private String qrToken;

    @Column(name = "qr_signature", nullable = false, length = 128)
    private String qrSignature;

    @Column(name = "checked_in_at")
    private LocalDateTime checkedInAt;

    @Column(name = "checked_in_by_staff_id")
    private UUID checkedInByStaffId;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
    }

    public boolean verifyQrSignature(String expectedSignature) {
        return this.qrSignature != null && this.qrSignature.equalsIgnoreCase(expectedSignature);
    }

    public void checkIn(UUID staffId) {
        this.status = "CHECKED_IN";
        this.checkedInAt = LocalDateTime.now();
        this.checkedInByStaffId = staffId;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public void setOrderId(UUID orderId) {
        this.orderId = orderId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public UUID getSlotId() {
        return slotId;
    }

    public void setSlotId(UUID slotId) {
        this.slotId = slotId;
    }

    public UUID getServiceId() {
        return serviceId;
    }

    public void setServiceId(UUID serviceId) {
        this.serviceId = serviceId;
    }

    public UUID getPetId() {
        return petId;
    }

    public void setPetId(UUID petId) {
        this.petId = petId;
    }

    public LocalDate getBookingDate() {
        return bookingDate;
    }

    public void setBookingDate(LocalDate bookingDate) {
        this.bookingDate = bookingDate;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalTime startTime) {
        this.startTime = startTime;
    }

    public LocalTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalTime endTime) {
        this.endTime = endTime;
    }

    public String getPetNameSnapshot() {
        return petNameSnapshot;
    }

    public void setPetNameSnapshot(String petNameSnapshot) {
        this.petNameSnapshot = petNameSnapshot;
    }

    public BigDecimal getServicePriceSnapshot() {
        return servicePriceSnapshot;
    }

    public void setServicePriceSnapshot(BigDecimal servicePriceSnapshot) {
        this.servicePriceSnapshot = servicePriceSnapshot;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getQrToken() {
        return qrToken;
    }

    public void setQrToken(String qrToken) {
        this.qrToken = qrToken;
    }

    public String getQrSignature() {
        return qrSignature;
    }

    public void setQrSignature(String qrSignature) {
        this.qrSignature = qrSignature;
    }

    public LocalDateTime getCheckedInAt() {
        return checkedInAt;
    }

    public void setCheckedInAt(LocalDateTime checkedInAt) {
        this.checkedInAt = checkedInAt;
    }

    public UUID getCheckedInByStaffId() {
        return checkedInByStaffId;
    }

    public void setCheckedInByStaffId(UUID checkedInByStaffId) {
        this.checkedInByStaffId = checkedInByStaffId;
    }
}
