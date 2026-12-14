package com.petcare.o2o.module.auth;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.exception.UnauthorizedException;
import com.petcare.o2o.common.security.JwtTokenProvider;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.module.auth.AuthDtos.AuthResponse;
import com.petcare.o2o.module.auth.AuthDtos.LoginRequest;
import com.petcare.o2o.module.auth.AuthDtos.RegisterRequest;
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

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final SecurityAuditService securityAuditService;

    public AuthService(
        UserRepository userRepository,
        PasswordEncoder passwordEncoder,
        JwtTokenProvider jwtTokenProvider,
        SecurityAuditService securityAuditService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.securityAuditService = securityAuditService;
    }

    @Transactional(noRollbackFor = { BadRequestException.class, UnauthorizedException.class })
    public AuthResponse login(LoginRequest req, HttpServletRequest httpReq) {
        String ip = IpUtils.extractClientIp(httpReq);
        String ua = IpUtils.extractUserAgent(httpReq);
        String email = req.email().trim().toLowerCase(Locale.ROOT);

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

    private UserPrincipal toPrincipal(User user) {
        return new UserPrincipal(
            user.getId(),
            user.getFullName(),
            user.getEmail(),
            user.getPhone(),
            user.getPasswordHash(),
            user.getRole(),
            user.getReferralCode(),
            user.getBranchId()
        );
    }

    private String generateUniqueReferralCode(String email) {
        String prefix = email.split("@")[0].replaceAll("[^a-zA-Z0-9]", "").toUpperCase(Locale.ROOT);
        if (prefix.isEmpty()) {
            prefix = "USER";
        }
        if (prefix.length() > 6) {
            prefix = prefix.substring(0, 6);
        }
        String candidate = "PET_" + prefix;
        while (userRepository.existsByReferralCodeIgnoreCase(candidate)) {
            candidate = "PET_" + prefix + (10 + RANDOM.nextInt(89));
        }
        return candidate;
    }
}
