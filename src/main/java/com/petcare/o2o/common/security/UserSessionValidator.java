package com.petcare.o2o.common.security;

import com.petcare.o2o.module.auth.User;
import com.petcare.o2o.module.auth.UserRepository;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Lightweight 30-second TTL cache verifying JWT claims against DB user state
 * (active flag, role, branchId, and tokenVersion). Explicitly evicted whenever
 * password, role, branch, active status, or user deletion occurs.
 */
@Component
public class UserSessionValidator {

    private static final long TTL_MS = 30_000L;
    private static final int MAX_ENTRIES = 2_048;

    private record CachedUserState(
        boolean active,
        String fullName,
        String email,
        String phone,
        String role,
        String referralCode,
        UUID branchId,
        int tokenVersion,
        long expiresAtMs
    ) {}

    private final UserRepository userRepository;
    private final ConcurrentHashMap<UUID, CachedUserState> cache = new ConcurrentHashMap<>();

    public UserSessionValidator(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public UserPrincipal validateAndRefresh(UserPrincipal parsed) {
        if (parsed == null || parsed.getId() == null) {
            return null;
        }
        CachedUserState state = getOrLoad(parsed.getId());
        if (state == null || !state.active() || state.tokenVersion() != parsed.getTokenVersion()) {
            return null;
        }
        return new UserPrincipal(
            parsed.getId(),
            state.fullName(),
            state.email(),
            state.phone(),
            "",
            state.role(),
            state.referralCode(),
            state.branchId(),
            state.tokenVersion()
        );
    }

    public void evict(UUID userId) {
        if (userId != null) {
            cache.remove(userId);
        }
    }

    private CachedUserState getOrLoad(UUID userId) {
        long now = System.currentTimeMillis();
        CachedUserState existing = cache.get(userId);
        if (existing != null && existing.expiresAtMs() > now) {
            return existing;
        }

        User dbUser = userRepository.findById(userId).orElse(null);
        if (dbUser == null) {
            cache.remove(userId);
            return null;
        }

        if (cache.size() >= MAX_ENTRIES) {
            cache.clear();
        }
        CachedUserState fresh = new CachedUserState(
            !Boolean.FALSE.equals(dbUser.getActive()),
            dbUser.getFullName(),
            dbUser.getEmail(),
            dbUser.getPhone(),
            dbUser.getRole(),
            dbUser.getReferralCode(),
            dbUser.getBranchId(),
            dbUser.getTokenVersion(),
            now + TTL_MS
        );
        cache.put(userId, fresh);
        return fresh;
    }
}
