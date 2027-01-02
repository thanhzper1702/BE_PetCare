package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.module.auth.SecurityAuditLogRepository;
import com.petcare.o2o.module.auth.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SecurityAuditLogRepository auditLogRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void emailLookupTreatsApostropheAsData() throws Exception {
        String email = "o'neil-" + System.nanoTime() + "@example.test";
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                    "fullName", "O'Neil", "email", email, "phone", "0912345678", "password", "private-test-123"))))
            .andExpect(status().isCreated());

        assertThat(userRepository.findByEmailIgnoreCase(email).orElseThrow().getEmail()).isEqualTo(email);
        assertThat(userRepository.findByEmailIgnoreCase(email.replace("'", ""))).isEmpty();
        assertThat(loginAndGetToken(email, "private-test-123")).isNotBlank();
    }

    @Test
    void cookieAloneDoesNotAuthenticateWritesAndOtherOriginsAreDenied() throws Exception {
        String token = loginAndGetToken("minhanh@petcare.vn", "password123");
        mockMvc.perform(post("/api/orders/checkout")
                .cookie(new Cookie("accessToken", token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(options("/api/orders/checkout")
                .header("Origin", "https://unlisted.example.test")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type"))
            .andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "%s", "password": "%s"}
                    """.formatted(email, password)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("accessToken").asText();
    }

    @Test
    void seedAccountsCanLoginAndRetrieveProfile() throws Exception {
        String customerToken = loginAndGetToken("minhanh@petcare.vn", "password123");
        loginAndGetToken("staff@petcare.vn", "password123");
        loginAndGetToken("admin@petcare.vn", "password123");

        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("minhanh@petcare.vn"))
            .andExpect(jsonPath("$.phone").value("0909 123 456"))
            .andExpect(jsonPath("$.referralCode").value("PET_MINH99"))
            .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void registerCreatesUserAndRejectsDuplicateEmail() throws Exception {
        String uniqueEmail = "newpet_" + System.nanoTime() + "@petcare.vn";
        String body = """
            {
              "fullName": "Trần Thảo Vy",
              "email": "%s",
              "phone": "0912345678",
              "password": "secret123"
            }
            """.formatted(uniqueEmail);

        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.user.email").value(uniqueEmail))
            .andExpect(jsonPath("$.user.phone").value("0912345678"))
            .andExpect(jsonPath("$.user.referralCode").isNotEmpty())
            .andReturn();

        String token = objectMapper.readTree(regRes.getResponse().getContentAsString())
            .get("accessToken").asText();

        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value("Trần Thảo Vy"));

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isConflict());
    }

    @Test
    void healthAndRootEndpointsAllowPublicGetAndHead() throws Exception {
        mockMvc.perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ok"))
            .andExpect(jsonPath("$.service").value("petcare-backend"));

        mockMvc.perform(head("/"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ok"));

        mockMvc.perform(head("/api/health"))
            .andExpect(status().isOk());
    }

    @Test
    void anonymousGuestIsBlockedWith401OnProtectedEndpoints() throws Exception {
        mockMvc.perform(post("/api/orders/checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/orders/me"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/pets"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/affiliate/summary"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/reviews")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void customerIsForbiddenFromStaffAndAdminEndpointsAndLoggedAsAnomalous() throws Exception {
        String customerToken = loginAndGetToken("minhanh@petcare.vn", "password123");
        long beforeCount = auditLogRepository.count();

        mockMvc.perform(post("/api/bookings/check-in")
                .header("Authorization", "Bearer " + customerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"qrToken": "PETCARE-QR|FAKE"}
                    """))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/audit-logs")
                .header("Authorization", "Bearer " + customerToken))
            .andExpect(status().isForbidden());

        assertThat(auditLogRepository.count()).isGreaterThanOrEqualTo(beforeCount + 2);
    }

    @Test
    void bruteForceLoginCreatesAnomalousAuditLogVisibleToAdmin() throws Exception {
        String bruteIp = "198.51.100.77";
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                    .header("X-Forwarded-For", bruteIp)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"email": "minhanh@petcare.vn", "password": "wrong-password-%d"}
                        """.formatted(i)))
                .andExpect(status().isUnauthorized());
        }

        // 6th attempt within 15 minutes from same IP is blocked with 429 Too Many Requests
        mockMvc.perform(post("/api/auth/login")
                .header("X-Forwarded-For", bruteIp)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "minhanh@petcare.vn", "password": "password123"}
                    """))
            .andExpect(status().isTooManyRequests());

        String adminToken = loginAndGetToken("admin@petcare.vn", "password123");
        MvcResult auditRes = mockMvc.perform(get("/api/admin/audit-logs?anomalousOnly=true&page=1&pageSize=20")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isArray())
            .andReturn();

        JsonNode items = objectMapper.readTree(auditRes.getResponse().getContentAsString()).get("items");
        boolean foundBruteIp = false;
        for (JsonNode item : items) {
            if (bruteIp.equals(item.get("ipAddress").asText()) && item.get("isAnomalous").asBoolean()) {
                foundBruteIp = true;
                break;
            }
        }
        assertThat(foundBruteIp).isTrue();
    }

    @Test
    void logoutRevokesJwtImmediatelyAndWritesAuditLog() throws Exception {
        String uniqueEmail = "logout_sec_" + System.nanoTime() + "@petcare.vn";
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Logout Test User",
                      "email": "%s",
                      "phone": "0912345678",
                      "password": "password123"
                    }
                    """.formatted(uniqueEmail)))
            .andExpect(status().isCreated())
            .andReturn();

        String token = objectMapper.readTree(regRes.getResponse().getContentAsString())
            .get("accessToken").asText();

        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/logout")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isNoContent());

        // Old JWT must be rejected immediately after server-side tokenVersion bump
        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isUnauthorized());

        String adminToken = loginAndGetToken("admin@petcare.vn", "password123");
        MvcResult auditRes = mockMvc.perform(get("/api/admin/audit-logs?page=1&pageSize=20")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode items = objectMapper.readTree(auditRes.getResponse().getContentAsString()).get("items");
        boolean foundLogout = false;
        for (JsonNode item : items) {
            if ("LOGOUT".equals(item.get("action").asText())) {
                foundLogout = true;
                break;
            }
        }
        assertThat(foundLogout).isTrue();
    }

    @Test
    void passwordChangeRevokesOldTokenAndSecurityHeadersArePresent() throws Exception {
        String uniqueEmail = "pw_sec_" + System.nanoTime() + "@petcare.vn";
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Password Test User",
                      "email": "%s",
                      "phone": "0912345679",
                      "password": "oldPassword123"
                    }
                    """.formatted(uniqueEmail)))
            .andExpect(status().isCreated())
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
            .andReturn();

        String oldToken = objectMapper.readTree(regRes.getResponse().getContentAsString())
            .get("accessToken").asText();

        MvcResult changeRes = mockMvc.perform(put("/api/auth/password")
                .header("Authorization", "Bearer " + oldToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword": "oldPassword123", "newPassword": "newPassword456"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.updated").value(true))
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andReturn();

        String newToken = objectMapper.readTree(changeRes.getResponse().getContentAsString())
            .get("accessToken").asText();

        // Old token revoked immediately; tampered token rejected; new token valid
        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + oldToken))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + newToken + "tampered"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + newToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(uniqueEmail));
    }
}
