package com.petcare.o2o.module.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record LoginRequest(
        @NotBlank(message = "Email không được để trống")
        @Email(message = "Email không đúng định dạng")
        String email,
        @NotBlank(message = "Mật khẩu không được để trống")
        String password
    ) {}

    public record RegisterRequest(
        @NotBlank(message = "Vui lòng nhập họ và tên")
        @Size(min = 2, max = 150, message = "Họ và tên phải từ 2 đến 150 ký tự")
        String fullName,
        @NotBlank(message = "Email không được để trống")
        @Email(message = "Email không đúng định dạng")
        String email,
        @NotBlank(message = "Số điện thoại không được để trống")
        @Size(min = 9, max = 30, message = "Số điện thoại không hợp lệ")
        String phone,
        @NotBlank(message = "Mật khẩu không được để trống")
        @Size(min = 6, max = 100, message = "Mật khẩu tối thiểu 6 ký tự")
        String password
    ) {}

    public record UserProfileDto(
        String id,
        String fullName,
        String email,
        String phone,
        String role,
        String branchId,
        String referralCode,
        String defaultAddress,
        boolean notifyVaccineEmail,
        boolean notifyPromoEmail
    ) {
        public static UserProfileDto from(User user) {
            return new UserProfileDto(
                user.getId().toString(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getRole(),
                user.getBranchId() != null ? user.getBranchId().toString() : null,
                user.getReferralCode(),
                user.getDefaultAddress(),
                user.getNotifyVaccineEmail() == null || Boolean.TRUE.equals(user.getNotifyVaccineEmail()),
                user.getNotifyPromoEmail() == null || Boolean.TRUE.equals(user.getNotifyPromoEmail())
            );
        }
    }

    public record UpdateProfileRequest(
        @NotBlank(message = "Vui lòng nhập họ và tên")
        @Size(min = 2, max = 150, message = "Họ và tên phải từ 2 đến 150 ký tự")
        String fullName,
        @NotBlank(message = "Số điện thoại không được để trống")
        @Size(min = 9, max = 30, message = "Số điện thoại không hợp lệ")
        String phone,
        @Size(max = 400, message = "Địa chỉ mặc định tối đa 400 ký tự")
        String defaultAddress,
        Boolean notifyVaccineEmail,
        Boolean notifyPromoEmail
    ) {}

    public record ChangePasswordRequest(
        @NotBlank(message = "Vui lòng nhập mật khẩu hiện tại")
        String currentPassword,
        @NotBlank(message = "Vui lòng nhập mật khẩu mới")
        @Size(min = 6, max = 100, message = "Mật khẩu mới tối thiểu 6 ký tự")
        String newPassword
    ) {}

    public record ChangePasswordResponse(
        boolean updated,
        String message,
        String accessToken
    ) {
        public ChangePasswordResponse(boolean updated, String message) {
            this(updated, message, null);
        }
    }

    public record AuthResponse(
        String accessToken,
        UserProfileDto user
    ) {}

    public record SecurityAuditLogDto(
        UUID id,
        UUID userId,
        String action,
        String ipAddress,
        String status,
        boolean isAnomalous,
        String details,
        LocalDateTime createdAt
    ) {
        public static SecurityAuditLogDto from(SecurityAuditLog log) {
            return new SecurityAuditLogDto(
                log.getId(),
                log.getUserId(),
                log.getAction(),
                log.getIpAddress(),
                log.getStatus(),
                Boolean.TRUE.equals(log.getIsAnomalous()),
                log.getDetails(),
                log.getCreatedAt()
            );
        }
    }
}
