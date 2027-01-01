package com.petcare.o2o.common.security;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public class UserPrincipal implements UserDetails {

    private final UUID id;
    private final String fullName;
    private final String email;
    private final String phone;
    private final String passwordHash;
    private final String role;
    private final String referralCode;
    private final UUID branchId;
    private final int tokenVersion;

    public UserPrincipal(
        UUID id,
        String fullName,
        String email,
        String phone,
        String passwordHash,
        String role,
        String referralCode,
        UUID branchId
    ) {
        this(id, fullName, email, phone, passwordHash, role, referralCode, branchId, 0);
    }

    public UserPrincipal(
        UUID id,
        String fullName,
        String email,
        String phone,
        String passwordHash,
        String role,
        String referralCode,
        UUID branchId,
        int tokenVersion
    ) {
        this.id = id;
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.passwordHash = passwordHash;
        this.role = role;
        this.referralCode = referralCode;
        this.branchId = branchId;
        this.tokenVersion = tokenVersion;
    }

    public UUID getId() {
        return id;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getRole() {
        return role;
    }

    public String getReferralCode() {
        return referralCode;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
