package com.petcare.o2o.module.auth;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.exception.TooManyRequestsException;
import com.petcare.o2o.common.exception.UnauthorizedException;
import com.petcare.o2o.common.security.JwtTokenProvider;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.security.UserSessionValidator;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.module.auth.AuthDtos.AuthResponse;
import com.petcare.o2o.module.auth.AuthDtos.ChangePasswordRequest;
import com.petcare.o2o.module.auth.AuthDtos.ChangePasswordResponse;
import com.petcare.o2o.module.auth.AuthDtos.LoginRequest;
import com.petcare.o2o.module.auth.AuthDtos.RegisterRequest;
import com.petcare.o2o.module.auth.AuthDtos.UpdateProfileRequest;
import com.petcare.o2o.module.auth.AuthDtos.UserProfileDto;
import jakarta.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] REFERRAL_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final SecurityAuditService securityAuditService;
    private final UserSessionValidator userSessionValidator;

    public AuthService(
        UserRepository userRepository,
        PasswordEncoder passwordEncoder,
        JwtTokenProvider jwtTokenProvider,
        SecurityAuditService securityAuditService,
        UserSessionValidator userSessionValidator
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.securityAuditService = securityAuditService;
        this.userSessionValidator = userSessionValidator;
    }

    public AuthResponse login(LoginRequest req, HttpServletRequest httpReq) {
        String ip = IpUtils.extractClientIp(httpReq);
        String ua = IpUtils.extractUserAgent(httpReq);
        String email = req.email().trim().toLowerCase(Locale.ROOT);

        if (securityAuditService.isIpLoginRateLimited(ip) || securityAuditService.isEmailLoginRateLimited(email)) {
            securityAuditService.record(
                null,
                "LOGIN_RATE_LIMITED",
                ip,
                ua,
                "BLOCKED",
                true,
                "Tạm khóa 15 phút do vượt ngưỡng đăng nhập sai (email: " + email + ")"
            );
            throw new TooManyRequestsException(
                "Bạn đã đăng nhập sai quá 5 lần. Vui lòng thử lại sau 15 phút."
            );
        }

        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null || !user.verifyPassword(req.password(), passwordEncoder)) {
            securityAuditService.recordLoginFailureAndDetectBruteForce(
                user != null ? user.getId() : null,
                ip,
                ua,
                email
            );
            throw new UnauthorizedException("Email hoặc mật khẩu không chính xác.");
        }

        if (Boolean.FALSE.equals(user.getActive())) {
            securityAuditService.record(
                user.getId(),
                "LOGIN_BLOCKED_INACTIVE",
                ip,
                ua,
                "BLOCKED",
                true,
                "Tài khoản đã bị tạm khóa tìm cách đăng nhập (email: " + email + ")"
            );
            throw new UnauthorizedException("Tài khoản đã bị tạm khóa. Vui lòng liên hệ Quản trị viên.");
        }

        securityAuditService.record(
            user.getId(),
            "LOGIN_SUCCESS",
            ip,
            ua,
            "SUCCESS",
            false,
            "Đăng nhập thành công (" + user.getRole() + ")"
        );

        String token = jwtTokenProvider.generateToken(toPrincipal(user));
        return new AuthResponse(token, UserProfileDto.from(user));
    }

    @Transactional
    public AuthResponse register(RegisterRequest req, HttpServletRequest httpReq) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email này đã được đăng ký tài khoản PetCare.");
        }

        User user = new User();
        user.setFullName(req.fullName().trim());
        user.setEmail(email);
        user.setPhone(req.phone().trim());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRole("CUSTOMER");
        user.setReferralCode(generateUniqueReferralCode(email));

        User saved = userRepository.saveAndFlush(user);

        securityAuditService.recordInCurrentTx(
            saved.getId(),
            "REGISTER",
            IpUtils.extractClientIp(httpReq),
            IpUtils.extractUserAgent(httpReq),
            "SUCCESS",
            false,
            "Đăng ký tài khoản mới"
        );

        String token = jwtTokenProvider.generateToken(toPrincipal(saved));
        return new AuthResponse(token, UserProfileDto.from(saved));
    }

    @Transactional(readOnly = true)
    public UserProfileDto getMe(UserPrincipal principal) {
        User user = userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));
        return UserProfileDto.from(user);
    }

    @Transactional
    public UserProfileDto updateMe(UserPrincipal principal, UpdateProfileRequest req) {
        User user = userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));
        user.setFullName(req.fullName().trim());
        user.setPhone(req.phone().trim());
        user.setDefaultAddress(
            req.defaultAddress() != null && !req.defaultAddress().isBlank()
                ? req.defaultAddress().trim()
                : null
        );
        if (req.notifyVaccineEmail() != null) {
            user.setNotifyVaccineEmail(req.notifyVaccineEmail());
        }
        if (req.notifyPromoEmail() != null) {
            user.setNotifyPromoEmail(req.notifyPromoEmail());
        }
        return UserProfileDto.from(userRepository.save(user));
    }

    @Transactional(noRollbackFor = { BadRequestException.class, TooManyRequestsException.class })
    public ChangePasswordResponse changePassword(
        UserPrincipal principal,
        ChangePasswordRequest req,
        HttpServletRequest httpReq
    ) {
        User user = userRepository.findById(principal.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản."));

        String ip = IpUtils.extractClientIp(httpReq);
        String ua = IpUtils.extractUserAgent(httpReq);

        if (securityAuditService.isPasswordChangeRateLimited(user.getId())) {
            throw new TooManyRequestsException(
                "Bạn đã nhập sai mật khẩu hiện tại quá nhiều lần. Vui lòng thử lại sau 15 phút."
            );
        }

        if (!user.verifyPassword(req.currentPassword(), passwordEncoder)) {
            securityAuditService.recordInCurrentTx(
                user.getId(),
                "PASSWORD_CHANGE",
                ip,
                ua,
                "FAILED",
                false,
                "Nhập sai mật khẩu hiện tại khi đổi mật khẩu"
            );
            throw new BadRequestException("Mật khẩu hiện tại không chính xác.");
        }

        if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Mật khẩu mới phải khác mật khẩu hiện tại.");
        }

        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        user.bumpTokenVersion();
        User saved = userRepository.saveAndFlush(user);
        userSessionValidator.evict(saved.getId());

        securityAuditService.recordInCurrentTx(
            saved.getId(),
            "PASSWORD_CHANGE",
            ip,
            ua,
            "SUCCESS",
            false,
            "Đổi mật khẩu tài khoản thành công"
        );
        String refreshedToken = jwtTokenProvider.generateToken(toPrincipal(saved));
        return new ChangePasswordResponse(true, "Đã cập nhật mật khẩu mới thành công!", refreshedToken);
    }

    @Transactional
    public void logout(UserPrincipal principal, HttpServletRequest httpReq) {
        if (principal == null || principal.getId() == null) {
            return;
        }
        User user = userRepository.findById(principal.getId()).orElse(null);
        if (user == null) {
            userSessionValidator.evict(principal.getId());
            return;
        }

        user.bumpTokenVersion();
        userRepository.saveAndFlush(user);
        userSessionValidator.evict(user.getId());

        securityAuditService.recordInCurrentTx(
            user.getId(),
            "LOGOUT",
            IpUtils.extractClientIp(httpReq),
            IpUtils.extractUserAgent(httpReq),
            "SUCCESS",
            false,
            "Đăng xuất và thu hồi JWT hiện tại (tokenVersion=" + user.getTokenVersion() + ")"
        );
    }

    private UserPrincipal toPrincipal(User user) {
        return new UserPrincipal(
            user.getId(),
            user.getFullName(),
            user.getEmail(),
            user.getPhone(),
            user.getPasswordHash(),
            user.getRole(),
            user.getReferralCode(),
            user.getBranchId(),
            user.getTokenVersion()
        );
    }

    public String generateUniqueReferralCode(String email) {
        String prefix = email.split("@")[0].replaceAll("[^a-zA-Z0-9]", "").toUpperCase(Locale.ROOT);
        if (prefix.isEmpty()) {
            prefix = "USER";
        }
        if (prefix.length() > 6) {
            prefix = prefix.substring(0, 6);
        }
        String candidate = "PET_" + prefix;
        int attempts = 0;
        while (userRepository.existsByReferralCodeIgnoreCase(candidate) && attempts < 20) {
            attempts++;
            StringBuilder suffix = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                suffix.append(REFERRAL_ALPHABET[RANDOM.nextInt(REFERRAL_ALPHABET.length)]);
            }
            candidate = "PET_" + prefix + suffix;
        }
        if (userRepository.existsByReferralCodeIgnoreCase(candidate)) {
            candidate = "PET_" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        }
        return candidate;
    }
}
