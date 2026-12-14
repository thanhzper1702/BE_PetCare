package com.petcare.o2o.module.booking;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.order.Order;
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

    private final BookingRepository bookingRepository;
    private final OrderRepository orderRepository;
    private final BranchRepository branchRepository;
    private final PetServiceRepository petServiceRepository;
    private final QrTokenService qrTokenService;
    private final SecurityAuditService securityAuditService;

    public BookingCheckinController(
        BookingRepository bookingRepository,
        OrderRepository orderRepository,
        BranchRepository branchRepository,
        PetServiceRepository petServiceRepository,
        QrTokenService qrTokenService,
        SecurityAuditService securityAuditService
    ) {
        this.bookingRepository = bookingRepository;
        this.orderRepository = orderRepository;
        this.branchRepository = branchRepository;
        this.petServiceRepository = petServiceRepository;
        this.qrTokenService = qrTokenService;
        this.securityAuditService = securityAuditService;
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

        Booking booking = bookingRepository.findByQrToken(request.qrToken().trim())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lịch hẹn với mã QR này"));

        Order order = orderRepository.findById(booking.getOrderId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng của lịch hẹn"));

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

        if ("CHECKED_IN".equals(booking.getStatus())) {
            throw new ConflictException("Lịch hẹn này đã được check-in trước đó lúc " + booking.getCheckedInAt());
        }

        if (!"PAID".equals(order.getStatus()) || !"CONFIRMED".equals(booking.getStatus())) {
            throw new BadRequestException("Lịch hẹn chưa hoàn tất thanh toán hoặc đã bị hủy");
        }

        booking.checkIn(staff.getId());
        bookingRepository.save(booking);

        securityAuditService.record(
            staff.getId(),
            "QR_CHECKIN",
            ip,
            ua,
            "SUCCESS",
            false,
            "Checked in booking " + booking.getId() + " for order " + order.getOrderCode()
        );

        String serviceName = petServiceRepository.findById(booking.getServiceId())
            .map(PetService::getName)
            .orElse("");

        return new CheckinResponse(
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
