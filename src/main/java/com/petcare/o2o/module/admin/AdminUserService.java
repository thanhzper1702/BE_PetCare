package com.petcare.o2o.module.admin;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserSessionValidator;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.module.admin.AdminDtos.AdminUserDto;
import com.petcare.o2o.module.admin.AdminDtos.CreateAdminUserRequest;
import com.petcare.o2o.module.admin.AdminDtos.UpdateAdminUserRequest;
import com.petcare.o2o.module.auth.AuthService;
import com.petcare.o2o.module.auth.SecurityAuditLogRepository;
import com.petcare.o2o.module.auth.SecurityAuditService;
import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.order.OrderRepository;
import com.petcare.o2o.module.pet.CareReminderRepository;
import com.petcare.o2o.module.review.ReviewRepository;
import com.petcare.o2o.module.tracking.TrackingEventRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminUserService {

    private static final Set<String> VALID_ROLES = Set.of(
        "CUSTOMER", "STAFF", "ADMIN", "ANALYTICS_VIEWER"
    );
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final UserRepository userRepository;
    private final BranchRepository branchRepository;
    private final BookingRepository bookingRepository;
    private final OrderRepository orderRepository;
    private final ReviewRepository reviewRepository;
    private final CareReminderRepository careReminderRepository;
    private final SecurityAuditLogRepository auditLogRepository;
    private final TrackingEventRepository trackingEventRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final SecurityAuditService securityAuditService;
    private final UserSessionValidator userSessionValidator;

    public AdminUserService(
        UserRepository userRepository,
        BranchRepository branchRepository,
        BookingRepository bookingRepository,
        OrderRepository orderRepository,
        ReviewRepository reviewRepository,
        CareReminderRepository careReminderRepository,
        SecurityAuditLogRepository auditLogRepository,
        TrackingEventRepository trackingEventRepository,
        PasswordEncoder passwordEncoder,
        AuthService authService,
        SecurityAuditService securityAuditService,
        UserSessionValidator userSessionValidator
    ) {
        this.userRepository = userRepository;
        this.branchRepository = branchRepository;
        this.bookingRepository = bookingRepository;
        this.orderRepository = orderRepository;
        this.reviewRepository = reviewRepository;
        this.careReminderRepository = careReminderRepository;
        this.auditLogRepository = auditLogRepository;
        this.trackingEventRepository = trackingEventRepository;
        this.passwordEncoder = passwordEncoder;
        this.authService = authService;
        this.securityAuditService = securityAuditService;
        this.userSessionValidator = userSessionValidator;
    }

    @Transactional(readOnly = true)
    public List<AdminUserDto> listUsers(String search, String role, String branchId) {
        Map<UUID, String> branchNameById = branchRepository.findAll().stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName));
        Map<UUID, Long> checkinsByStaff = bookingRepository.countCheckinsByStaff().stream()
            .collect(Collectors.toMap(
                BookingRepository.StaffCheckinCount::getStaffId,
                BookingRepository.StaffCheckinCount::getCheckinCount
            ));
        Map<UUID, Long> ordersByUser = orderRepository.countOrdersByUser().stream()
            .collect(Collectors.toMap(
                OrderRepository.UserOrderCount::getUserId,
                OrderRepository.UserOrderCount::getOrderCount
            ));

        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";
        String normRole = role != null ? role.trim().toUpperCase(Locale.ROOT) : "";
        String normBranch = branchId != null ? branchId.trim() : "";

        return userRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt")).stream()
            .filter(u -> normRole.isEmpty() || "ALL".equals(normRole) || normRole.equalsIgnoreCase(u.getRole()))
            .filter(u -> normBranch.isEmpty()
                || "ALL".equalsIgnoreCase(normBranch)
                || (u.getBranchId() != null && normBranch.equalsIgnoreCase(u.getBranchId().toString())))
            .filter(u -> {
                if (q.isEmpty()) return true;
                String bName = u.getBranchId() != null
                    ? branchNameById.getOrDefault(u.getBranchId(), "")
                    : "";
                return u.getFullName().toLowerCase(Locale.ROOT).contains(q)
                    || u.getEmail().toLowerCase(Locale.ROOT).contains(q)
                    || u.getPhone().toLowerCase(Locale.ROOT).contains(q)
                    || u.getReferralCode().toLowerCase(Locale.ROOT).contains(q)
                    || bName.toLowerCase(Locale.ROOT).contains(q);
            })
            .sorted(Comparator
                .comparingInt((User u) -> roleSortWeight(u.getRole()))
                .thenComparing(User::getCreatedAt, Comparator.reverseOrder()))
            .map(u -> toDto(u, branchNameById, checkinsByStaff, ordersByUser))
            .toList();
    }

    @Transactional
    public AdminUserDto createUser(
        CreateAdminUserRequest req,
        UUID actorId,
        HttpServletRequest httpRequest
    ) {
        if (req == null) {
            throw new BadRequestException("Thiếu dữ liệu tạo tài khoản.");
        }
        String fullName = normalizeName(req.fullName());
        String email = normalizeEmail(req.email());
        String phone = normalizePhone(req.phone());
        String role = normalizeRole(req.role());
        String rawPassword = req.password() != null ? req.password().trim() : "";
        if (rawPassword.length() < 6 || rawPassword.length() > 100) {
            throw new BadRequestException("Mật khẩu phải từ 6 đến 100 ký tự.");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email này đã được đăng ký tài khoản PetCare.");
        }

        UUID resolvedBranchId = resolveBranchForRole(role, req.branchId());

        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setPhone(phone);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole(role);
        user.setBranchId(resolvedBranchId);
        user.setReferralCode(authService.generateUniqueReferralCode(email));
        user.setActive(req.active() == null || Boolean.TRUE.equals(req.active()));

        User saved = userRepository.saveAndFlush(user);
        recordAudit(
            actorId,
            "ADMIN_USER_CREATE",
            httpRequest,
            "Tạo tài khoản " + saved.getEmail() + " (vai trò " + saved.getRole() + ")"
        );
        return buildSingleDto(saved);
    }

    @Transactional
    public AdminUserDto updateUser(
        UUID userId,
        UpdateAdminUserRequest req,
        UUID actorId,
        HttpServletRequest httpRequest
    ) {
        if (req == null) {
            throw new BadRequestException("Thiếu dữ liệu cập nhật tài khoản.");
        }
        User target = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));

        String fullName = normalizeName(req.fullName());
        String phone = normalizePhone(req.phone());
        String role = normalizeRole(req.role());
        boolean nextActive = req.active() == null
            ? (target.getActive() == null || Boolean.TRUE.equals(target.getActive()))
            : Boolean.TRUE.equals(req.active());

        if (actorId != null && actorId.equals(userId)) {
            if (!"ADMIN".equals(role)) {
                throw new BadRequestException("Không thể tự hạ quyền tài khoản Quản trị đang đăng nhập.");
            }
            if (!nextActive) {
                throw new BadRequestException("Không thể tự khóa tài khoản Quản trị đang đăng nhập.");
            }
        }

        UUID resolvedBranchId = resolveBranchForRole(role, req.branchId());

        if (req.newPassword() != null && !req.newPassword().isBlank()) {
            String trimmed = req.newPassword().trim();
            if (trimmed.length() < 6 || trimmed.length() > 100) {
                throw new BadRequestException("Mật khẩu mới phải từ 6 đến 100 ký tự.");
            }
            target.setPasswordHash(passwordEncoder.encode(trimmed));
        }

        String previousRole = target.getRole();
        UUID previousBranchId = target.getBranchId();
        boolean previousActive = target.getActive() == null || Boolean.TRUE.equals(target.getActive());
        boolean passwordChanged = req.newPassword() != null && !req.newPassword().isBlank();
        boolean securityChanged = passwordChanged
            || !role.equals(previousRole)
            || !java.util.Objects.equals(previousBranchId, resolvedBranchId)
            || previousActive != nextActive;

        target.setFullName(fullName);
        target.setPhone(phone);
        target.setRole(role);
        target.setBranchId(resolvedBranchId);
        target.setActive(nextActive);
        if (securityChanged) {
            target.bumpTokenVersion();
        }

        User saved = userRepository.saveAndFlush(target);
        userSessionValidator.evict(saved.getId());
        recordAudit(
            actorId,
            "ADMIN_USER_UPDATE",
            httpRequest,
            "Cập nhật tài khoản " + saved.getEmail()
                + " (vai trò: " + previousRole + " -> " + saved.getRole()
                + ", trạng thái: " + (nextActive ? "Hoạt động" : "Tạm khóa") + ")"
        );
        return buildSingleDto(saved);
    }

    @Transactional
    public AdminUserDto patchUserStatus(
        UUID userId,
        Boolean nextActive,
        UUID actorId,
        HttpServletRequest httpRequest
    ) {
        User target = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));

        boolean currentActive = target.getActive() == null || Boolean.TRUE.equals(target.getActive());
        boolean resolvedActive = nextActive == null ? !currentActive : Boolean.TRUE.equals(nextActive);

        if (actorId != null && actorId.equals(userId) && !resolvedActive) {
            throw new BadRequestException("Không thể tự khóa tài khoản Quản trị đang đăng nhập.");
        }

        target.setActive(resolvedActive);
        target.bumpTokenVersion();
        User saved = userRepository.saveAndFlush(target);
        userSessionValidator.evict(saved.getId());
        recordAudit(
            actorId,
            "ADMIN_USER_STATUS",
            httpRequest,
            (resolvedActive ? "Mở khóa" : "Tạm khóa") + " tài khoản " + saved.getEmail()
        );
        return buildSingleDto(saved);
    }

    @Transactional
    public void deleteUser(UUID userId, UUID actorId, HttpServletRequest httpRequest) {
        if (actorId != null && actorId.equals(userId)) {
            throw new BadRequestException("Không thể tự xóa tài khoản Quản trị đang đăng nhập.");
        }
        User target = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));

        boolean hasBusinessHistory = orderRepository.existsByUserIdOrReferrerUserId(userId, userId)
            || bookingRepository.existsByCheckedInByStaffId(userId)
            || reviewRepository.existsByUserId(userId)
            || careReminderRepository.existsByUserId(userId);
        if (hasBusinessHistory) {
            throw new ConflictException(
                "Tài khoản đã phát sinh đơn hàng, đánh giá hoặc lượt check-in nên không thể xóa vĩnh viễn. Vui lòng chuyển sang trạng thái Tạm khóa."
            );
        }

        auditLogRepository.clearUserReference(userId);
        trackingEventRepository.clearUserReference(userId);
        String deletedEmail = target.getEmail();
        String deletedRole = target.getRole();
        userRepository.deleteById(userId);
        userRepository.flush();
        userSessionValidator.evict(userId);

        recordAudit(
            actorId,
            "ADMIN_USER_DELETE",
            httpRequest,
            "Xóa tài khoản " + deletedEmail + " (vai trò " + deletedRole + ")"
        );
    }

    private AdminUserDto buildSingleDto(User user) {
        Map<UUID, String> branchNameById = branchRepository.findAll().stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName));
        Map<UUID, Long> checkinsByStaff = bookingRepository.countCheckinsByStaff().stream()
            .collect(Collectors.toMap(
                BookingRepository.StaffCheckinCount::getStaffId,
                BookingRepository.StaffCheckinCount::getCheckinCount
            ));
        Map<UUID, Long> ordersByUser = orderRepository.countOrdersByUser().stream()
            .collect(Collectors.toMap(
                OrderRepository.UserOrderCount::getUserId,
                OrderRepository.UserOrderCount::getOrderCount
            ));
        return toDto(user, branchNameById, checkinsByStaff, ordersByUser);
    }

    private AdminUserDto toDto(
        User user,
        Map<UUID, String> branchNameById,
        Map<UUID, Long> checkinsByStaff,
        Map<UUID, Long> ordersByUser
    ) {
        String branchId = user.getBranchId() != null ? user.getBranchId().toString() : null;
        String branchName = user.getBranchId() != null
            ? branchNameById.getOrDefault(user.getBranchId(), null)
            : null;
        return new AdminUserDto(
            user.getId().toString(),
            user.getFullName(),
            user.getEmail(),
            user.getPhone(),
            user.getRole(),
            branchId,
            branchName,
            user.getReferralCode(),
            user.getActive() == null || Boolean.TRUE.equals(user.getActive()),
            user.getCreatedAt(),
            checkinsByStaff.getOrDefault(user.getId(), 0L),
            ordersByUser.getOrDefault(user.getId(), 0L)
        );
    }

    private UUID resolveBranchForRole(String role, String rawBranchId) {
        if (!"STAFF".equals(role)) {
            return null;
        }
        if (rawBranchId == null || rawBranchId.isBlank()) {
            throw new BadRequestException("Nhân viên quầy (STAFF) bắt buộc phải chọn chi nhánh phụ trách.");
        }
        UUID branchUuid;
        try {
            branchUuid = UUID.fromString(rawBranchId.trim());
        } catch (IllegalArgumentException ex) {
            return branchRepository.findByCode(rawBranchId.trim())
                .map(Branch::getId)
                .orElseThrow(() -> new BadRequestException("Chi nhánh được chọn không tồn tại."));
        }
        if (!branchRepository.existsById(branchUuid)) {
            throw new BadRequestException("Chi nhánh được chọn không tồn tại.");
        }
        return branchUuid;
    }

    private String normalizeName(String raw) {
        String trimmed = raw != null ? raw.trim() : "";
        if (trimmed.length() < 2 || trimmed.length() > 150) {
            throw new BadRequestException("Họ và tên phải từ 2 đến 150 ký tự.");
        }
        return trimmed;
    }

    private String normalizeEmail(String raw) {
        String email = raw != null ? raw.trim().toLowerCase(Locale.ROOT) : "";
        if (email.isEmpty() || email.length() > 180 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new BadRequestException("Email không đúng định dạng.");
        }
        return email;
    }

    private String normalizePhone(String raw) {
        String phone = raw != null ? raw.trim() : "";
        if (phone.length() < 9 || phone.length() > 30) {
            throw new BadRequestException("Số điện thoại phải từ 9 đến 30 ký tự.");
        }
        return phone;
    }

    private String normalizeRole(String raw) {
        String role = raw != null ? raw.trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_ROLES.contains(role)) {
            throw new BadRequestException("Vai trò tài khoản không hợp lệ (chấp nhận: ADMIN, STAFF, ANALYTICS_VIEWER, CUSTOMER).");
        }
        return role;
    }

    private int roleSortWeight(String role) {
        return switch (role) {
            case "ADMIN" -> 0;
            case "STAFF" -> 1;
            case "ANALYTICS_VIEWER" -> 2;
            default -> 3;
        };
    }

    private void recordAudit(UUID actorId, String action, HttpServletRequest httpRequest, String details) {
        if (httpRequest == null) {
            securityAuditService.recordInCurrentTx(actorId, action, "system", "admin-console", "SUCCESS", false, details);
            return;
        }
        securityAuditService.recordInCurrentTx(
            actorId,
            action,
            IpUtils.extractClientIp(httpRequest),
            IpUtils.extractUserAgent(httpRequest),
            "SUCCESS",
            false,
            details
        );
    }
}
