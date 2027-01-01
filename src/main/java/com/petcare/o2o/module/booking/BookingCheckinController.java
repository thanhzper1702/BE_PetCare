package com.petcare.o2o.module.booking;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.notification.NotificationService;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderHistory;
import com.petcare.o2o.module.order.OrderRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bookings")
@Tag(name = "Booking Check-in", description = "Staff QR verification and O2O check-in")
@SecurityRequirement(name = "bearerAuth")
public class BookingCheckinController {

    private static final DateTimeFormatter CHECKIN_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");
    private static final DateTimeFormatter DATE_VN = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final BookingRepository bookingRepository;
    private final OrderHistory history;
    private final OrderRepository orderRepository;
    private final BranchRepository branchRepository;
    private final PetServiceRepository petServiceRepository;
    private final UserRepository userRepository;
    private final QrTokenService qrTokenService;
    private final SecurityAuditService securityAuditService;
    private final NotificationService notificationService;

    public BookingCheckinController(
        BookingRepository bookingRepository,
        OrderHistory history,
        OrderRepository orderRepository,
        BranchRepository branchRepository,
        PetServiceRepository petServiceRepository,
        UserRepository userRepository,
        QrTokenService qrTokenService,
        SecurityAuditService securityAuditService,
        NotificationService notificationService
    ) {
        this.bookingRepository = bookingRepository;
        this.history = history;
        this.orderRepository = orderRepository;
        this.branchRepository = branchRepository;
        this.petServiceRepository = petServiceRepository;
        this.userRepository = userRepository;
        this.qrTokenService = qrTokenService;
        this.securityAuditService = securityAuditService;
        this.notificationService = notificationService;
    }

    @PostMapping("/check-in")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    @Transactional
    @Operation(summary = "Verify booking QR token and perform staff check-in")
    public CheckinResponse checkIn(
        @Valid @RequestBody CheckinRequest request,
        @AuthenticationPrincipal UserPrincipal staff,
        HttpServletRequest httpRequest
    ) {
        String ip = IpUtils.extractClientIp(httpRequest);
        String ua = IpUtils.extractUserAgent(httpRequest);

        String token = request.qrToken().trim();
        Order order = bookingRepository.orderIdForToken(token).flatMap(orderRepository::lockById)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng của lịch hẹn"));
        Booking booking = bookingRepository.findByQrToken(token)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lịch hẹn với mã QR này"));

        Branch branch = branchRepository.findById(booking.getBranchId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chi nhánh của lịch hẹn"));

        if (!qrTokenService.verifyBookingQr(booking, order.getOrderCode(), branch.getCode())) {
            securityAuditService.record(
                staff.getId(),
                "QR_VERIFY",
                ip,
                ua,
                "FAILED",
                true,
                "Invalid QR signature for booking " + booking.getId()
            );
            throw new BadRequestException("Chữ ký QR không hợp lệ hoặc đã bị giả mạo");
        }

        User dbUser = userRepository.findById(staff.getId()).orElse(null);
        if (dbUser == null || Boolean.FALSE.equals(dbUser.getActive())) {
            securityAuditService.record(
                staff.getId(),
                "QR_CHECKIN",
                ip,
                ua,
                "FAILED",
                true,
                "Locked or missing account attempted QR check-in for booking " + booking.getId()
            );
            throw new ForbiddenException("Tài khoản không hợp lệ hoặc đã bị tạm khóa, không thể thực hiện check-in.");
        }

        String effectiveRole = dbUser.getRole();
        UUID effectiveBranchId = dbUser.getBranchId();

        if ("STAFF".equalsIgnoreCase(effectiveRole)) {
            if (effectiveBranchId == null) {
                securityAuditService.record(
                    staff.getId(),
                    "QR_CHECKIN",
                    ip,
                    ua,
                    "FAILED",
                    true,
                    "Staff account has no assigned branch for booking " + booking.getId()
                );
                throw new ForbiddenException("Tài khoản nhân viên chưa được gán chi nhánh để thực hiện check-in.");
            }
            if (!effectiveBranchId.equals(booking.getBranchId())) {
                securityAuditService.record(
                    staff.getId(),
                    "QR_CHECKIN",
                    ip,
                    ua,
                    "FAILED",
                    true,
                    "Staff branch mismatch: staffBranch=" + effectiveBranchId + ", bookingBranch=" + booking.getBranchId()
                );
                throw new ForbiddenException(
                    "Lịch hẹn này thuộc chi nhánh " + branch.getName() + ", bạn chỉ được phép check-in cho chi nhánh mình phụ trách."
                );
            }
        } else if (effectiveBranchId != null && !effectiveBranchId.equals(booking.getBranchId())) {
            throw new ForbiddenException(
                "Lịch hẹn này thuộc chi nhánh " + branch.getName() + ", không khớp với chi nhánh được phân công."
            );
        }

        if ("CHECKED_IN".equals(booking.getStatus())) {
            String formattedTime = booking.getCheckedInAt() != null
                ? booking.getCheckedInAt().format(CHECKIN_TIME_FMT)
                : "";
            throw new ConflictException("Lịch hẹn này đã được check-in trước đó lúc " + formattedTime);
        }
        if ("IN_SERVICE".equals(booking.getStatus())
            || "READY_FOR_PICKUP".equals(booking.getStatus())
            || "COMPLETED".equals(booking.getStatus())) {
            throw new ConflictException("Lịch hẹn này đã qua bước check-in (trạng thái hiện tại: " + booking.getStatus() + ").");
        }

        boolean orderReadyForCheckin = "PAID".equals(order.getStatus())
            || ("PROCESSING".equals(order.getStatus()) && ("PAY_AT_STORE".equals(order.getPaymentMethod()) || order.recognizesRevenue()));
        if (!orderReadyForCheckin || !"CONFIRMED".equals(booking.getStatus())) {
            throw new BadRequestException("Lịch hẹn chưa hoàn tất thanh toán hoặc đã bị hủy");
        }

        LocalDate today = LocalDate.now();
        if (booking.getBookingDate().isBefore(today)) {
            throw new BadRequestException(
                "Lịch hẹn ngày " + booking.getBookingDate().format(DATE_VN) + " đã quá hạn, không thể check-in."
            );
        }
        if (booking.getBookingDate().isAfter(today)) {
            throw new BadRequestException(
                "Chưa đến ngày hẹn (" + booking.getBookingDate().format(DATE_VN) + "), chỉ được phép check-in đúng ngày hẹn."
            );
        }

        booking.checkIn(staff.getId());
        history.add(order.getId(), staff, "Check-in QR · " + booking.getPetNameSnapshot());
        bookingRepository.save(booking);

        String serviceName = petServiceRepository.findById(booking.getServiceId())
            .map(PetService::getName)
            .orElse("");

        notificationService.createNotification(
            order.getUserId(),
            "BOOKING",
            "success",
            "Đã check-in lịch hẹn #" + order.getOrderCode(),
            "Bé " + booking.getPetNameSnapshot() + " đã check-in thành công tại " + branch.getName() + ".",
            "/tai-khoan/lich-hen",
            order.getOrderCode(),
            booking.getId(),
            "checkin_" + booking.getId()
        );
        securityAuditService.recordInCurrentTx(
            staff.getId(),
            "QR_CHECKIN",
            ip,
            ua,
            "SUCCESS",
            false,
            "Checked in booking " + booking.getId() + " for order " + order.getOrderCode()
        );

        String message = "Check-in thành công cho đơn " + order.getOrderCode()
            + " (Bé " + booking.getPetNameSnapshot() + ", " + booking.getStartTime()
            + " ngày " + booking.getBookingDate() + ").";

        return new CheckinResponse(
            true,
            message,
            booking.getId(),
            order.getOrderCode(),
            booking.getStatus(),
            booking.getPetNameSnapshot(),
            serviceName,
            branch.getName(),
            booking.getBookingDate(),
            booking.getStartTime(),
            booking.getEndTime(),
            booking.getCheckedInAt(),
            booking.getCheckedInByStaffId()
        );
    }

    public record CheckinRequest(@NotBlank(message = "Mã QR không được để trống") String qrToken) {}

    public record CheckinResponse(
        boolean valid,
        String message,
        UUID bookingId,
        String orderCode,
        String status,
        String petName,
        String serviceName,
        String branchName,
        LocalDate bookingDate,
        LocalTime startTime,
        LocalTime endTime,
        LocalDateTime checkedInAt,
        UUID checkedInByStaffId
    ) {}
}
