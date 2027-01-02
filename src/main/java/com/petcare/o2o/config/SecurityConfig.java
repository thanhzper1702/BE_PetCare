package com.petcare.o2o.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.common.exception.ApiErrorResponse;
import com.petcare.o2o.common.security.JwtAuthenticationFilter;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.common.util.IpUtils;
import com.petcare.o2o.module.auth.SecurityAuditService;
import java.time.Instant;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final SecurityAuditService securityAuditService;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public SecurityConfig(
        JwtAuthenticationFilter jwtAuthenticationFilter,
        SecurityAuditService securityAuditService,
        AppProperties appProperties,
        ObjectMapper objectMapper
    ) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.securityAuditService = securityAuditService;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // Authenticated requests require an explicit Bearer header. No session cookie is used.
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .headers(headers -> headers
                .contentTypeOptions(org.springframework.security.config.Customizer.withDefaults())
                .frameOptions(frame -> frame.deny())
                .referrerPolicy(ref -> ref.policy(
                    ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN
                ))
                .permissionsPolicyHeader(pp -> pp.policy("camera=(), microphone=(), geolocation=()"))
            )
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(eh -> eh
                .authenticationEntryPoint((request, response, ex) -> {
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    objectMapper.writeValue(
                        response.getWriter(),
                        new ApiErrorResponse(
                            HttpStatus.UNAUTHORIZED.value(),
                            "Vui lòng đăng nhập để thực hiện chức năng này.",
                            Instant.now(),
                            null
                        )
                    );
                })
                .accessDeniedHandler((request, response, ex) -> {
                    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                    var userId = (auth != null && auth.getPrincipal() instanceof UserPrincipal p)
                        ? p.getId()
                        : null;
                    securityAuditService.record(
                        userId,
                        "ACCESS_DENIED",
                        IpUtils.extractClientIp(request),
                        IpUtils.extractUserAgent(request),
                        "DENIED",
                        true,
                        "Truy cập trái phép endpoint: " + request.getRequestURI()
                    );
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    objectMapper.writeValue(
                        response.getWriter(),
                        new ApiErrorResponse(
                            HttpStatus.FORBIDDEN.value(),
                            "Bạn không có quyền truy cập chức năng này.",
                            Instant.now(),
                            null
                        )
                    );
                })
            )
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/", "/api/health").permitAll()
                .requestMatchers(HttpMethod.HEAD, "/", "/api/health").permitAll()
                .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/products/**", "/api/services/**", "/api/combos/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/branches/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/vouchers").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/vouchers/validate").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/orders/*/invoice.pdf").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/payments/vnpay/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/qr/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/reviews/me").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/reviews/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/newsletter/subscribe").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/events/batch").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/bookings/check-in").hasAnyRole("STAFF", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/admin/analytics/overview", "/api/admin/analytics/revenue-target")
                    .hasAnyRole("ADMIN", "ANALYTICS_VIEWER")
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                .anyRequest().access(AuthorizationManagers.allOf(
                    AuthenticatedAuthorizationManager.authenticated(),
                    (authentication, request) -> new AuthorizationDecision(authentication.get().getAuthorities().stream()
                        .noneMatch(authority -> "ROLE_ANALYTICS_VIEWER".equals(authority.getAuthority())))
                ))
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = appProperties.cors() != null && appProperties.cors().allowedOrigins() != null
            ? appProperties.cors().allowedOrigins()
            : List.of("http://localhost:5173");
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"));
        config.setAllowedHeaders(List.of(
            "Authorization",
            "Content-Type",
            "Accept",
            "Origin",
            "X-Requested-With",
            "Cache-Control"
        ));
        config.setExposedHeaders(List.of("Content-Disposition"));
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
