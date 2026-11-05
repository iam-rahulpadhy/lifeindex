package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.entity.DailyLedger;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.repository.DailyLedgerRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase1SecurityAndFoundationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DailyLedgerRepository dailyLedgerRepository;

    private String registerAndGetToken(String username, String email) throws Exception {
        String payload = """
            {
              "username": "%s",
              "email": "%s",
              "displayName": "Test User",
              "password": "StrongPassword123"
            }
            """.formatted(username, email);

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.token").isNotEmpty())
            .andExpect(jsonPath("$.username").value(username))
            .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("token").asText();
    }

    @Test
    void newUserStartsAtIndex100AndRequiresAuthForProfileUpdate() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = "user_" + suffix;
        String token = registerAndGetToken(username, username + "@example.com");

        User savedUser = userRepository.findByUsername(username).orElseThrow();
        assertThat(savedUser.getInitialIndex()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(savedUser.getTimezone()).isEqualTo("UTC");

        mockMvc.perform(get("/api/stock/summary")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentPrice").value(100.00))
            .andExpect(jsonPath("$.dailyChange").value(0.00))
            .andExpect(jsonPath("$.totalEntries").value(0));

        // Unauthenticated profile update must fail with 401 (never NPE / 500)
        mockMvc.perform(put("/api/auth/profile")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"Hacker\"}"))
            .andExpect(status().isUnauthorized());

        // Authenticated profile update works
        mockMvc.perform(put("/api/auth/profile")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"displayName\":\"Updated Name\",\"bio\":\"Focused\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Updated Name"));
    }

    @Test
    void duplicateRegistrationReturnsConflictWithoutStackTrace() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = "dup_" + suffix;
        registerAndGetToken(username, username + "@example.com");

        String dupPayload = """
            {
              "username": "%s",
              "email": "other_%s@example.com",
              "password": "StrongPassword123"
            }
            """.formatted(username, suffix);

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(dupPayload))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").isNotEmpty())
            .andExpect(jsonPath("$", not(hasKey("trace"))));
    }

    @Test
    void manualLedgerMutationsAreDisabledAndReadOnlyHistoryIsUserScoped() throws Exception {
        String s1 = UUID.randomUUID().toString().substring(0, 8);
        String s2 = UUID.randomUUID().toString().substring(0, 8);
        String aliceUsername = "alice_" + s1;
        String tokenA = registerAndGetToken(aliceUsername, aliceUsername + "@example.com");
        String tokenB = registerAndGetToken("bob_" + s2, "bob_" + s2 + "@example.com");

        // Manual price entry endpoints are disabled (410 Gone)
        mockMvc.perform(post("/api/ledger")
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "entryDate": "2026-12-10",
                      "closingPrice": 102.50,
                      "summaryText": "Manual attempt."
                    }
                    """))
            .andExpect(status().isGone());

        // Seeded legacy/finalized ledger entry is readable only by its owner
        User alice = userRepository.findByUsername(aliceUsername).orElseThrow();
        DailyLedger seeded = dailyLedgerRepository.save(DailyLedger.builder()
            .user(alice)
            .entryDate(LocalDate.of(2026, 12, 10))
            .closingPrice(new BigDecimal("102.50"))
            .percentageChange(new BigDecimal("2.5000"))
            .summaryText("Seeded historical entry")
            .build());

        mockMvc.perform(get("/api/ledger/" + seeded.getId())
                .header("Authorization", "Bearer " + tokenA))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.closingPrice").value(102.50));

        mockMvc.perform(put("/api/ledger/" + seeded.getId())
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "entryDate": "2026-12-10",
                      "closingPrice": 199.00,
                      "summaryText": "Tampered"
                    }
                    """))
            .andExpect(status().isGone());

        mockMvc.perform(delete("/api/ledger/" + seeded.getId())
                .header("Authorization", "Bearer " + tokenA))
            .andExpect(status().isGone());

        MvcResult milestoneResult = mockMvc.perform(post("/api/milestones")
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "Finish Phase 1",
                      "targetDate": "2026-12-20",
                      "isCompleted": false
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();

        String milestoneId = objectMapper.readTree(milestoneResult.getResponse().getContentAsString()).get("id").asText();

        // Bob cannot read Alice's ledger or delete Alice's milestone
        mockMvc.perform(get("/api/ledger/" + seeded.getId())
                .header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/milestones/" + milestoneId)
                .header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isNotFound());

        // Bob's index remains 100.00
        mockMvc.perform(get("/api/stock/summary")
                .header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentPrice").value(100.00));
    }

    @Test
    void avatarUploadRejectsActiveContentAndServesVerifiedPngWithSecurityHeaders() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = "avatar_" + suffix;
        String token = registerAndGetToken(username, username + "@example.com");

        MockMultipartFile svgFile = new MockMultipartFile(
            "file", "avatar.svg", "image/svg+xml",
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/users/me/avatar")
                .file(svgFile)
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isBadRequest());

        MockMultipartFile disguisedHtml = new MockMultipartFile(
            "file", "fake.png", "image/png",
            "<html><body>xss</body></html>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/users/me/avatar")
                .file(disguisedHtml)
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isBadRequest());

        byte[] validPng = new byte[] {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        };
        MockMultipartFile pngFile = new MockMultipartFile("file", "avatar.png", "image/png", validPng);
        mockMvc.perform(multipart("/api/users/me/avatar")
                .file(pngFile)
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/users/" + username + "/avatar"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "image/png"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
            .andExpect(content().bytes(validPng));

        mockMvc.perform(get("/api/users/nonexistent_user_123/avatar"))
            .andExpect(status().isNotFound());
    }

    @Test
    void passwordResetIsSafelyDisabledWithoutMailConfigAndCorsIsExplicit() throws Exception {
        mockMvc.perform(get("/api/auth/features"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.passwordResetEnabled").value(false))
            .andExpect(jsonPath("$.aiMode").value("synthetic"))
            .andExpect(jsonPath("$.externalAiConfigured").value(false))
            .andExpect(jsonPath("$.aiPrivacyNotice").isNotEmpty());

        mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"someone@example.com\"}"))
            .andExpect(status().isServiceUnavailable());

        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"abc\",\"newPassword\":\"NewPassword123\"}"))
            .andExpect(status().isServiceUnavailable());

        mockMvc.perform(options("/api/auth/login")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));

        mockMvc.perform(options("/api/auth/login")
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "POST"))
            .andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
