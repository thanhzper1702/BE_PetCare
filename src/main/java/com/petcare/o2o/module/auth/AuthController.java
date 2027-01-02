package com.petcare.o2o.module.auth;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.auth.AuthDtos.AuthResponse;
import com.petcare.o2o.module.auth.AuthDtos.ChangePasswordRequest;
import com.petcare.o2o.module.auth.AuthDtos.ChangePasswordResponse;
import com.petcare.o2o.module.auth.AuthDtos.LoginRequest;
import com.petcare.o2o.module.auth.AuthDtos.RegisterRequest;
import com.petcare.o2o.module.auth.AuthDtos.UpdateProfileRequest;
import com.petcare.o2o.module.auth.AuthDtos.UserProfileDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpReq) {
        return authService.login(request, httpReq);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest httpReq) {
        return authService.register(request, httpReq);
    }

    @GetMapping("/me")
    public UserProfileDto me(@AuthenticationPrincipal UserPrincipal principal) {
        return authService.getMe(principal);
    }

    @PutMapping("/me")
    public UserProfileDto updateMe(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody UpdateProfileRequest request
    ) {
        return authService.updateMe(principal, request);
    }

    @PutMapping("/password")
    public ChangePasswordResponse changePassword(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody ChangePasswordRequest request,
        HttpServletRequest httpReq
    ) {
        return authService.changePassword(principal, request, httpReq);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
        @AuthenticationPrincipal UserPrincipal principal,
        HttpServletRequest httpReq
    ) {
        authService.logout(principal, httpReq);
    }
}
