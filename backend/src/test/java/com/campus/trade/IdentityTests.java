package com.campus.trade;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.identity.*;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

@SpringBootTest(properties = {"app.identity.mode=simulated", "app.identity.scan-ms=3600000"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
class IdentityTests {
    @Autowired AuthService auth;
    @Autowired VerificationService verification;
    @Autowired UserRepository users;
    @Autowired ApplicationRepository applications;
    @Autowired StateHistory history;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @Autowired MockMvc mvc;
    @Autowired PrivateFields crypto;
    @org.springframework.boot.test.mock.mockito.MockBean CampusCodeMailer mailer;
    final org.mockito.ArgumentCaptor<String> deliveredCode = org.mockito.ArgumentCaptor.forClass(String.class);
    static final String MAILBOX = "student@campus.example.edu";

    @Test
    void lateCampusReplyCannotUndoAnAccountRestriction() {
        var owner = register("20267105");
        var delayed =
                new CampusIdentityAdapter() {
                    public String source() {
                        return "IF01";
                    }

                    public Result check(String ticket, Claims expected) {
                        // 模拟校园响应到达前，另一事务已提交对用户的限权决定。
                        db.update(
                                "update user_account set account_status='RESTRICTED' where id=?",
                                owner.getId());
                        return Result.APPROVED;
                    }
                };
        var service =
                new VerificationService(
                        users, applications, delayed, history, transactions, mailer, db, crypto, false, "");
        var error =
                assertThrows(BusinessError.class, () -> service.submit(owner.getId(), "ticket"));
        assertEquals(409, error.status);
        assertEquals(AccountStatus.RESTRICTED, auth.profile(owner.getId()).get("accountStatus"));
        assertFalse(
                auth.profile(owner.getId()).get("verificationStatus")
                        == VerificationStatus.VERIFIED);
    }

    @Test
    void v1RecordsMigrateOnceAndKeepRestrictedStatus() {
        String url =
                "jdbc:h2:mem:legacy_"
                        + java.util.UUID.randomUUID()
                        + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        var ds = new org.springframework.jdbc.datasource.DriverManagerDataSource(url, "sa", "");
        var flyway =
                org.flywaydb.core.Flyway.configure()
                        .dataSource(ds)
                        .locations("classpath:db/migration/common");
        flyway.target("1").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        for (var status : java.util.List.of("ACTIVE", "RESTRICTED", "BANNED")) {
            jdbc.update(
                    "insert into user_account"
                        + " (id,student_id,nickname,real_name,college,account_status,role)"
                        + " values(?,?,?,?,?,?,?)",
                    status,
                    status,
                    "历史用户",
                    "历史姓名",
                    "学院",
                    status,
                    "STUDENT");
        }
        flyway.target("2").load().migrate();
        var upgrade = new LegacyIdentityUpgrade(jdbc, crypto);
        upgrade.run(null);
        for (var status : java.util.List.of("ACTIVE", "RESTRICTED", "BANNED")) {
            var row = jdbc.queryForMap("select * from user_account where id=?", status);
            assertEquals(
                    status.equals("ACTIVE") ? "UNVERIFIED" : status, row.get("account_status"));
            assertEquals("UNVERIFIED", row.get("verification_status"));
            assertEquals(crypto.index(status), row.get("student_index"));
            assertEquals("历史姓名", crypto.decrypt((String) row.get("real_name")));
            assertEquals(status, crypto.decrypt((String) row.get("student_id")));
        }
        String encrypted =
                jdbc.queryForObject(
                        "select real_name from user_account where id='ACTIVE'", String.class);
        upgrade.run(null);
        assertEquals(
                encrypted,
                jdbc.queryForObject(
                        "select real_name from user_account where id='ACTIVE'", String.class));
    }

    private UserAccount register(String id) {
        return auth.register(new RegisterRequest(id, "测试昵称", "陈同学", "计算机学院", "password123"));
    }

    private String token(String studentId) {
        return "Bearer " + auth.login(new LoginRequest(studentId, "password123")).get("token");
    }

    private VerificationService offline() {
        return new VerificationService(
                users,
                applications,
                new FormalIdentityAdapter(mapper, "", ""),
                history,
                transactions,
                mailer, db, crypto,
                true,
                "campus.example.edu");
    }

    @Test
    void matchingDemoIdentityVerifiesAndProfileFieldsArePrivate() throws Exception {
        var u = register("20260001");
        assertEquals(AccountStatus.UNVERIFIED, u.getAccountStatus());
        String bearer = token(u.getStudentId());
        mvc.perform(
                        post("/api/auth/applications")
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(
                                        mapper.writeValueAsString(
                                                java.util.Map.of("ticket", "S1-DEMO-20260001"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("APPROVED"));
        mvc.perform(
                        patch("/api/auth/me")
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content(
                                        mapper.writeValueAsString(
                                                java.util.Map.of(
                                                        "nickname",
                                                        "我的昵称",
                                                        "email",
                                                        "student@example.org"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("我的昵称"))
                .andExpect(jsonPath("$.data.verificationSource").value("SIMULATED"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());
        var row =
                db.queryForMap(
                        "select student_id,real_name,email,student_index from user_account where"
                                + " id=?",
                        u.getId());
        assertNotEquals("20260001", row.get("student_id"));
        assertNotEquals("陈同学", row.get("real_name"));
        assertNotEquals("student@example.org", row.get("email"));
        assertEquals(crypto.index("20260001"), row.get("student_index"));
        mvc.perform(get("/api/auth/applications/pending").header("Authorization", bearer))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidMaterialsReturnAfterThreeAttemptsAndAllowReapplication() {
        var u = register("20267101");
        for (int i = 1; i <= 3; i++) {
            var result = verification.submit(u.getId(), "S1-DEMO-20260001");
            assertEquals(i, result.failures());
            assertEquals(i == 3 ? "REJECTED" : "INVALID", result.stage());
        }
        assertEquals(AccountStatus.UNVERIFIED, auth.profile(u.getId()).get("accountStatus"));
        assertEquals(1, verification.submit(u.getId(), "wrong").failures());
    }

    @Test
    void manualReviewRequiresOutageMatchingOwnerEmailDomainAndReviewer() {
        var owner = register("20267102");
        var other = register("20267103");
        var svc = offline();
        var check = svc.submit(owner.getId(), "ticket");
        assertTrue(check.fallbackAvailable());
        assertEquals("UNAVAILABLE", check.stage());
        assertEquals(AccountStatus.VERIFYING, auth.profile(owner.getId()).get("accountStatus"));
        assertThrows(BusinessError.class, () -> svc.sendCode(other.getId(), check.id(), MAILBOX));
        assertThrows(BusinessError.class, () -> svc.sendCode(owner.getId(), check.id(), "student@external.edu"));
        assertThrows(BusinessError.class, () -> svc.fallback(owner.getId(), check.id(), MAILBOX, "000000"));
        assertEquals("UNAVAILABLE", svc.sendCode(owner.getId(), check.id(), MAILBOX).stage());
        org.mockito.Mockito.verify(mailer).deliver(org.mockito.Mockito.eq(MAILBOX), deliveredCode.capture());
        var code = deliveredCode.getValue();
        assertTrue(code.matches("[0-9]{6}"));
        var row = db.queryForMap("select email, email_code_digest from auth_application where id=?", check.id());
        assertNotEquals(MAILBOX, row.get("email"));
        assertTrue(((String) row.get("email_code_digest")).matches("[a-f0-9]{64}"));
        assertThrows(BusinessError.class, () -> svc.sendCode(owner.getId(), check.id(), MAILBOX));
        assertThrows(BusinessError.class, () -> svc.fallback(owner.getId(), check.id(), "other@campus.example.edu", code));
        assertThrows(BusinessError.class, () -> svc.fallback(other.getId(), check.id(), MAILBOX, code));
        var auditorId = users.findByStudentIndex(crypto.index("90000002")).orElseThrow().getId();
        assertThrows(BusinessError.class, () -> svc.review(auditorId, check.id(), true));
        assertEquals("MANUAL", svc.fallback(owner.getId(), check.id(), MAILBOX, code).stage());
        assertEquals(AccountStatus.VERIFYING, auth.profile(owner.getId()).get("accountStatus"));
        assertThrows(BusinessError.class, () -> svc.fallback(owner.getId(), check.id(), MAILBOX, code));
        assertThrows(BusinessError.class, () -> svc.review(other.getId(), check.id(), true));
        var auditor = users.findByStudentIndex(crypto.index("90000002")).orElseThrow();
        assertEquals("APPROVED", svc.review(auditor.getId(), check.id(), true).stage());
        assertEquals("MANUAL_FALLBACK", auth.profile(owner.getId()).get("verificationSource"));
        assertThrows(BusinessError.class, () -> svc.review(auditor.getId(), check.id(), true));
    }

    @Test
    void codeExpiresAndCannotSurviveFiveWrongGuessesOrAnIf01Retry() {
        var owner = register("20267106").getId();
        var svc = offline();
        var id = svc.submit(owner, "ticket").id();
        for (var scenario : java.util.List.of("attempts", "expiry", "retry")) {
            db.update("delete from campus_email_send where user_id=?", owner);
            org.mockito.Mockito.clearInvocations(mailer);
            svc.sendCode(owner, id, MAILBOX);
            org.mockito.Mockito.verify(mailer).deliver(org.mockito.Mockito.eq(MAILBOX), deliveredCode.capture());
            var code = deliveredCode.getValue();
            switch (scenario) {
                case "attempts" -> {
                    var wrong = code.equals("000000") ? "000001" : "000000";
                    for (int i = 0; i < 5; i++)
                        assertThrows(BusinessError.class, () -> svc.fallback(owner, id, MAILBOX, wrong));
                }
                case "expiry" -> db.update("update auth_application set email_code_expires_at=? where id=?",
                        LocalDateTime.now().minusSeconds(1), id);
                case "retry" -> assertEquals("UNAVAILABLE", svc.submit(owner, "new-ticket").stage());
            }
            assertThrows(BusinessError.class, () -> svc.fallback(owner, id, MAILBOX, code));
        }
    }

    @Test
    void fallbackEndpointsRequireCodeAndRespondWithoutMailboxOrSecret() throws Exception {
        var owner = register("20267108");
        var path = "/api/auth/applications/" + offline().submit(owner.getId(), "ticket").id() + "/fallback";
        String bearer = token(owner.getStudentId());
        var mailbox = java.util.Map.of("email", MAILBOX);
        mvc.perform(post(path).header("Authorization", bearer).contentType("application/json")
                        .content(mapper.writeValueAsBytes(mailbox)))
                .andExpect(status().isBadRequest());
        var response = mvc.perform(post(path + "/code").header("Authorization", bearer).contentType("application/json")
                        .content(mapper.writeValueAsBytes(mailbox)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.stage").value("UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString();
        org.mockito.Mockito.verify(mailer).deliver(org.mockito.Mockito.eq(MAILBOX), deliveredCode.capture());
        var code = deliveredCode.getValue();
        assertFalse(response.contains(MAILBOX));
        var payload = mapper.readTree(response).get("data");
        assertFalse(payload.has("emailCodeDigest"));
        assertFalse(payload.has("code"));
        mvc.perform(post(path).header("Authorization", bearer).contentType("application/json")
                        .content(mapper.writeValueAsBytes(java.util.Map.of("email", MAILBOX, "code", code))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.stage").value("MANUAL"));
    }

    @Test
    void pendingLegacyManualRequiresFreshProofAfterMigration() {
        String url = "jdbc:h2:mem:legacy_otp_" + java.util.UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        var ds = new org.springframework.jdbc.datasource.DriverManagerDataSource(url, "sa", "");
        var flyway = org.flywaydb.core.Flyway.configure().dataSource(ds)
                .locations("classpath:db/migration/common");
        flyway.target("15").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("""
                insert into user_account(id,student_id,nickname,real_name,college,account_status)
                values('owner','20261001','student','name','college','VERIFYING')
                """);
        for (String stage : java.util.List.of("MANUAL", "APPROVED"))
            jdbc.update("""
                    insert into auth_application(id,user_id,stage,source,email,failures,attempt,submitted_at,last_attempt_at)
                    values(?,'owner',?,'MANUAL_FALLBACK',?,0,1,current_timestamp,current_timestamp)
                    """, stage, stage, crypto.encrypt(MAILBOX));
        flyway.target("17").load().migrate();
        var row = jdbc.queryForMap("select * from auth_application where id='MANUAL'");
        assertEquals("UNAVAILABLE", row.get("stage"));
        assertEquals("IF01", row.get("source"));
        assertNull(row.get("email"));
        assertNull(row.get("email_verified_at"));
        assertNotNull(row.get("unavailable_since"));
        assertEquals("APPROVED", jdbc.queryForObject("select stage from auth_application where id='APPROVED'", String.class));
    }

    @Test
    void mailFailureInvalidatesCodeAndUsesTheSameAccountQuota() {
        var owner = register("20267107").getId();
        var svc = offline();
        var id = svc.submit(owner, "ticket").id();
        org.mockito.Mockito.doThrow(new IllegalStateException("transport detail"))
                .when(mailer).deliver(org.mockito.Mockito.anyString(), org.mockito.Mockito.anyString());
        assertEquals(503, assertThrows(BusinessError.class, () -> svc.sendCode(owner, id, MAILBOX)).status);
        assertNull(db.queryForObject("select email_code_digest from auth_application where id=?", String.class, id));
        var now = LocalDateTime.now();
        db.update("update campus_email_send set sent_at=? where user_id=?", now.minusMinutes(2), owner);
        for (int i = 3; i <= 6; i++)
            db.update("insert into campus_email_send(user_id,sent_at) values(?,?)", owner, now.minusMinutes(i));
        assertEquals(409, assertThrows(BusinessError.class, () -> svc.sendCode(owner, id, "new@campus.example.edu")).status);
        assertEquals("UNAVAILABLE", svc.status(owner).stage());
    }

    @Test
    void prolongedOutageExpiresAndSkipsWeekend() {
        assertEquals(
                LocalDateTime.of(2026, 12, 2, 9, 0),
                VerificationService.deadline(LocalDateTime.of(2026, 11, 27, 9, 0)));
        var u = register("20267104");
        var svc = offline();
        var check = svc.submit(u.getId(), "ticket");
        db.update(
                "update auth_application set unavailable_since=? where id=?",
                LocalDateTime.now().minusDays(8),
                check.id());
        svc.expire();
        assertEquals("EXPIRED", svc.status(u.getId()).stage());
        assertEquals(AccountStatus.UNVERIFIED, auth.profile(u.getId()).get("accountStatus"));
    }
}
