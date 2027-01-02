package com.petcare.o2o.module.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class OrderDtos {

    private OrderDtos() {}

    public record VoucherRuleDto(
        String code,
        String description,
        BigDecimal minSubtotal,
        Integer discountPercent,
        BigDecimal maxDiscount,
        BigDecimal flatDiscount,
        boolean active,
        int usageCount,
        Integer usageLimit,
        Integer perCustomer,
        boolean newCustomerOnly,
        boolean stackable,
        LocalDateTime expiresAt
    ) {
        public static VoucherRuleDto from(Voucher v) {
            boolean isPercent = !"FLAT".equalsIgnoreCase(v.getDiscountType());
            return new VoucherRuleDto(
                v.getCode(),
                v.getDescription(),
                v.getMinOrderValue(),
                isPercent && v.getDiscountValue() != null ? v.getDiscountValue().intValue() : null,
                v.getMaxDiscount(),
                !isPercent ? v.getDiscountValue() : null,
                Boolean.TRUE.equals(v.getActive()),
                v.getUsedCount() != null ? v.getUsedCount() : 0,
                v.getUsageLimit(),
                v.getPerCustomer(), v.isNewCustomerOnly(), v.isStackable(),
                v.getExpiresAt()
            );
        }
    }

    public record VoucherValidateRequest(
        @NotBlank(message = "Vui lòng nhập mã giảm giá")
        String code,
        @NotNull(message = "Subtotal không hợp lệ")
        @DecimalMin("0")
        BigDecimal subtotal,
        Boolean hasOtherDiscount
    ) {}

    public record VoucherValidationResult(
        boolean valid,
        String code,
        BigDecimal discountAmount,
        String description,
        String message
    ) {}

    public record ProductLineRequest(
        @NotBlank String productId,
        @Min(1) int quantity,
        Boolean isCrossSell,
        String comboId,
        BigDecimal expectedUnitPrice
    ) {}

    public record PetInfoRequest(
        @NotBlank(message = "Vui lòng nhập tên thú cưng")
        String petName,
        @NotBlank(message = "Vui lòng chọn loài thú cưng")
        String petType,
        BigDecimal weightKg,
        String notes,
        LocalDate lastVaccineDate
    ) {}

    public record BookingLineRequest(
        @NotBlank String serviceId,
        @NotBlank String branchId,
        @NotNull LocalDate bookingDate,
        @NotBlank String startTime,
        @NotBlank String endTime,
        @NotNull @Valid PetInfoRequest petInfo
    ) {}

    public record AttributionRequest(
        String sessionId,
        String gaClientId,
        String gaSessionId,
        String utmSource,
        String utmMedium,
        String utmCampaign,
        String refCode
    ) {}

    public record CheckoutRequest(
        @NotBlank(message = "Vui lòng nhập họ tên")
        String customerName,
        @NotBlank(message = "Email không được để trống")
        @Email(message = "Email không hợp lệ")
        String customerEmail,
        @NotBlank(message = "Số điện thoại không được để trống")
        String customerPhone,
        @NotBlank(message = "Vui lòng chọn phương thức nhận hàng")
        String deliveryMethod,
        String shippingAddress,
        String pickupBranchId,
        String paymentMethod,
        String voucherCode,
        @Valid List<ProductLineRequest> productItems,
        @Valid List<BookingLineRequest> bookingItems,
        BigDecimal expectedTotal,
        AttributionRequest attribution
    ) {}

    public record CheckoutResponse(
        String orderId,
        String orderCode,
        BigDecimal totalAmount,
        String vnpayPaymentUrl,
        LocalDateTime expiresAt
    ) {}

    public record OrderProductItemDto(
        String productId,
        String slug,
        String name,
        String imageUrl,
        int quantity,
        BigDecimal unitPrice
    ) {}

    public record OrderBookingDto(
        String bookingId,
        String serviceId,
        String serviceSlug,
        String serviceImageUrl,
        String branchId,
        String serviceName,
        String branchName,
        String bookingDate,
        String startTime,
        String endTime,
        String petName,
        String status,
        BigDecimal unitPrice,
        String qrToken
    ) {}

    public record OrderRecordDto(
        String orderId,
        String orderCode,
        LocalDateTime createdAt,
        LocalDateTime expiresAt,
        String status,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal shippingFee,
        BigDecimal totalAmount,
        String deliveryMethod,
        String paymentMethod,
        String paymentStatus,
        String fulfillmentStatus,
        String refundStatus,
        String shippingAddress,
        String voucherCode,
        String utmSource,
        String refCode,
        String invoicePdfUrl,
        boolean revenueRecognized,
        List<OrderProductItemDto> productItems,
        List<OrderBookingDto> bookings
    ) {}
}
