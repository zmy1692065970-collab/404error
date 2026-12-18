package com.campus.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campus.trade.domain.*;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.campus.trade.service.ReportService;
import com.campus.trade.service.GovernanceMaintenanceJob;

/** S4 举报、处置、申诉与恢复的端到端回归。 */
@SpringBootTest(properties = "governance.supplement-days=5")
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class GovernanceTests {

    @Autowired ReportService reportService;
    @Autowired GovernanceMaintenanceJob maintenance;
    @Autowired com.campus.trade.notify.NotificationDispatcher dispatcher;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ItemRepository items;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate db;

    private record Session(String token, String userId) {
        String header() {
            return "Bearer " + token;
        }
    }

    private Session register(String studentId) throws Exception {
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "studentId",
                                studentId,
                                "nickname",
                                "治理" + studentId.substring(studentId.length() - 4),
                                "realName",
                                "治理测试",
                                "college",
                                "计算机学院",
                                "password",
                                "password123"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        return login(studentId, "password123");
    }

    private Session login(String studentId, String password) throws Exception {
        String response =
                mvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"studentId\":\""
                                                        + studentId
                                                        + "\",\"password\":\""
                                                        + password
                                                        + "\"}"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        JsonNode data = mapper.readTree(response).path("data");
        return new Session(data.path("token").asText(), data.path("user").path("id").asText());
    }

    private Session verifiedStudent(String studentId) throws Exception {
        Session session = register(studentId);
        var account = users.findById(session.userId()).orElseThrow();
        users.save(account.markDemoVerified());
        return login(studentId, "password123");
    }

    private Session auditor() throws Exception {
        return login("90000002", "audit123");
    }

    private Session admin() throws Exception {
        return login("90000001", "admin123");
    }

    private Item listedItem(String sellerId) {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("治理测试商品" + (System.nanoTime() % 10000));
        item.setDescription("用于举报治理测试的商品");
        item.setPrice(new BigDecimal("19.90"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item);
    }

    /** 直接落一行已上传未关联的证据，绕开对象存储上传。 */
    private String evidenceRow(String uploaderId) {
        String id = "ev-" + System.nanoTime();
        db.update(
                "INSERT INTO report_evidence (id, uploader_id, object_key, created_at) VALUES (?,?,?,now())",
                id,
                uploaderId,
                uploaderId + "/" + id + ".png");
        return id;
    }

    private String createReport(Session reporter, Item item, String type) throws Exception {
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "targetType", "ITEM",
                                "targetId", item.getId(),
                                "reportType", type,
                                "description", "该商品描述与实际严重不符，疑似诈骗，请平台核实。",
                                "evidence", java.util.List.of(evidenceRow(reporter.userId()))));
        String response =
                mvc.perform(
                                post("/api/reports")
                                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                        .header("Authorization", reporter.header())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.status").value("PENDING"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return mapper.readTree(response).path("data").path("id").asText();
    }

    @Test
    void reportRequiresVerificationAndRejectsDuplicateWithinOneDay() throws Exception {
        Session seller = verifiedStudent("20269601");
        Session reporter = register("20269602");
        Item item = listedItem(seller.userId());
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "targetType", "ITEM",
                                "targetId", item.getId(),
                                "reportType", "FRAUD",
                                "description", "该商品疑似诈骗，描述与实物不符，请核实处理。",
                                "evidence", java.util.List.of(evidenceRow(reporter.userId()))));
        mvc.perform(
                        post("/api/reports")
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                .header("Authorization", reporter.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isForbidden());

        var account = users.findById(reporter.userId()).orElseThrow();
        users.save(account.markDemoVerified());
        Session verified = login("20269602", "password123");
        createReport(verified, item, "FRAUD");

        mvc.perform(
                        post("/api/reports")
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                .header("Authorization", verified.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        mapper.writeValueAsString(
                                                Map.of(
                                                        "targetType", "ITEM",
                                                        "targetId", item.getId(),
                                                        "reportType", "HARASSMENT",
                                                        "description", "再次举报同一商品，应被 24 小时去重拦截。",
                                                        "evidence",
                                                                java.util.List.of(
                                                                        evidenceRow(verified.userId()))))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RULE_VIOLATION"));

        Integer notices =
                db.queryForObject(
                        "SELECT count(*) FROM s1_notification WHERE entity_type='REPORT' AND recipient_id=?",
                        Integer.class,
                        seller.userId());
        assertTrue(notices != null && notices >= 1);
        String reason =
                db.queryForObject(
                        "SELECT reason FROM s1_notification WHERE entity_type='REPORT' AND recipient_id=? LIMIT 1",
                        String.class,
                        seller.userId());
        assertFalse(reason.contains(verified.userId()), "通知不得出现举报人 ID");
    }

    @Test
    void auditorCanRequestMoreEvidenceAndReporterCanSupplement() throws Exception {
        Session seller = verifiedStudent("20269591");
        Session reporter = verifiedStudent("20269592");
        Item item = listedItem(seller.userId());
        String reportId = createReport(reporter, item, "FALSE_INFO");
        Session auditor = auditor();

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/claim")
                                .header("Authorization", auditor.header()))
                .andExpect(status().isOk());
        String reason = "请补充商品页面中标注亮度档位的截图。";
        String endpoint = "/api/admin/reports/" + reportId + "/request-evidence";
        for (String invalid : java.util.List.of("  ", "字".repeat(301))) {
            mvc.perform(post(endpoint).header("Authorization", auditor.header())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of("reason", invalid))))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post(endpoint).header("Authorization", auditor.header())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("reason", reason))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportedItemTitle").value(item.getTitle()))
                .andExpect(jsonPath("$.data.evidenceRequestReason").value(reason))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.evidenceDeadline").isNotEmpty());

        mvc.perform(get("/api/reports/" + reportId).header("Authorization", reporter.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evidenceRequestReason").value(reason))
                .andExpect(jsonPath("$.data.canSupplement").value(true));
        String actionable = "$.data[?(@.canSupplement == true)].targetId";
        mvc.perform(get("/api/me/notifications").header("Authorization", reporter.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath(actionable, org.hamcrest.Matchers.contains(reportId)));
        Integer notices = db.queryForObject(
                "SELECT count(*) FROM s1_notification WHERE recipient_id=? AND entity_id=? AND reason LIKE ?",
                Integer.class, reporter.userId(), reportId, "%" + reason + "%");
        assertEquals(1, notices);
        mvc.perform(post("/api/admin/reports/" + reportId + "/claim").header("Authorization", auditor.header()))
                .andExpect(status().isConflict());

        // ST-35：举报人在期限内补交证据后回到待受理，可被重新领取。
        mvc.perform(
                        post("/api/reports/" + reportId + "/evidence")
                                .header("Authorization", reporter.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"evidence\":[\""
                                                + evidenceRow(reporter.userId())
                                                + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.canSupplement").value(false));
        mvc.perform(get("/api/me/notifications").header("Authorization", reporter.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath(actionable).isEmpty());

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/claim")
                                .header("Authorization", auditor.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFYING"));
    }

    @Test
    void onlyReporterCanOpenDismissalDetailsFromTheirNotice() throws Exception {
        Session seller = verifiedStudent("20269741"), reporter = verifiedStudent("20269742"), admin = admin();
        String id = createReport(reporter, listedItem(seller.userId()), "FALSE_INFO");
        reportService.claim(id, admin.userId());
        String reason = "已核对商品实拍图与描述，二者标注的型号一致。";
        reportService.dismiss(id, admin.userId(), reason);
        var events = db.queryForList("SELECT id FROM event_outbox WHERE aggregate_id=? AND event_type='REPORT_DISMISSED'", String.class, id);
        assertEquals(2, events.size());
        for (String event : events) dispatcher.dispatchOne(event, LocalDateTime.now().plusSeconds(1));
        for (Session viewer : List.of(reporter, seller)) {
            String json = mvc.perform(get("/api/notifications").header("Authorization", viewer.header()))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var matching = mapper.readTree(json).at("/data/items").findParents("templateCode").stream()
                    .filter(n -> id.equals(n.path("refId").asText()) && "REPORT_DISMISSED".equals(n.path("templateCode").asText()))
                    .findFirst().orElseThrow();
            assertEquals(viewer.equals(reporter), matching.required("canViewReport").asBoolean());
        }
        mvc.perform(get("/api/reports/" + id).header("Authorization", reporter.header()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.resolutionReason").value(reason));
        mvc.perform(get("/api/reports/" + id).header("Authorization", seller.header())).andExpect(status().isForbidden());
    }

    @Test
    void expiredEvidenceReturnsToHumanReviewExactlyOnce() throws Exception {
        checkSupplementRace(true, "20269731", "20269732");
    }

    @Test
    void timelyEvidenceSurvivesConcurrentSweeps() throws Exception {
        checkSupplementRace(false, "20269733", "20269734");
    }

    private void checkSupplementRace(boolean expired, String sellerNumber, String reporterNumber) throws Exception {
        Session seller = verifiedStudent(sellerNumber);
        Session reporter = verifiedStudent(reporterNumber);
        Session reviewer = auditor();
        String id = createReport(reporter, listedItem(seller.userId()), "FALSE_INFO");
        reportService.claim(id, reviewer.userId());
        var before = LocalDateTime.now();
        var ticket = reportService.requestEvidence(id, reviewer.userId(), "请补交商品说明页");
        assertFalse(ticket.getEvidenceDeadline().isBefore(before.plusDays(5)));
        assertFalse(ticket.getEvidenceDeadline().isAfter(LocalDateTime.now().plusDays(5)));
        if (expired) {
            db.update("UPDATE report_ticket SET evidence_deadline=? WHERE id=?", before.minusSeconds(1), id);
        }
        String evidenceId = evidenceRow(reporter.userId());
        String body = mapper.writeValueAsString(Map.of("evidence", List.of(evidenceId)));
        var ready = new CyclicBarrier(3);
        var pool = Executors.newFixedThreadPool(3);
        try {
            Callable<Void> sweep = () -> {
                ready.await(10, TimeUnit.SECONDS);
                maintenance.sweep();
                return null;
            };
            var first = pool.submit(sweep);
            var second = pool.submit(sweep);
            var submit = pool.submit(() -> {
                ready.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/api/reports/" + id + "/evidence")
                                .header("Authorization", reporter.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andReturn().getResponse().getStatus();
            });
            assertEquals(expired ? 409 : 200, submit.get(20, TimeUnit.SECONDS));
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(expired ? 0 : 1, db.queryForObject(
                "SELECT count(*) FROM report_evidence WHERE id=? AND report_id=?", Integer.class, evidenceId, id));
        assertEquals(expired ? 1 : 0, db.queryForObject(
                "SELECT count(*) FROM s1_notification WHERE entity_id=? AND state='EVIDENCE_EXPIRED'", Integer.class, id));
        assertEquals(expired ? 1 : 0, db.queryForObject(
                "SELECT count(*) FROM state_transition_log WHERE entity_type='REPORT' AND entity_id=? AND actor_id='SYSTEM'",
                Integer.class, id));
        assertEquals(0, db.queryForObject(
                "SELECT count(*) FROM s1_notification WHERE entity_id=? AND state IN ('DISMISSED', 'EVIDENCE_EXPIRED') AND recipient_id=?",
                Integer.class, id, seller.userId()));
        assertEquals("PENDING", reportService.mineOne(id, reporter.userId()).status());
        assertEquals("VERIFYING", reportService.claim(id, reviewer.userId()).getStatus().name());
    }

    @Test
    void auditorClaimsAndSuggestsButCannotExecuteBan() throws Exception {
        Session seller = verifiedStudent("20269611");
        Session reporter = verifiedStudent("20269612");
        Item item = listedItem(seller.userId());
        String reportId = createReport(reporter, item, "FRAUD");
        Session auditor = auditor();

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/claim")
                                .header("Authorization", auditor.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFYING"));

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/suggestion")
                                .header("Authorization", auditor.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"outcome\":\"SANCTION\",\"sanctionType\":\"BAN\",\"basisItems\":\"BR-13\",\"reason\":\"核实确认存在诈骗行为\"}"))
                .andExpect(status().isOk());

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/sanction")
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                .header("Authorization", auditor.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"type\":\"BAN\",\"basisItems\":\"BR-13\",\"reason\":\"诈骗\",\"confirm\":true}"))
                .andExpect(status().isForbidden());

        assertEquals("VERIFYING", reportStatus(reportId));
    }

    @Test
    void auditorCanSuggestDismissalWithoutBasis() throws Exception {
        Session seller = verifiedStudent("20269631");
        Session reporter = verifiedStudent("20269632");
        Item item = listedItem(seller.userId());
        String reportId = createReport(reporter, item, "FRAUD");
        Session auditor = auditor();

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/claim")
                                .header("Authorization", auditor.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFYING"));

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/suggestion")
                                .header("Authorization", auditor.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"outcome\":\"DISMISS\",\"reason\":\"现有证据不足以认定违规\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestion").value("DISMISS"))
                .andExpect(jsonPath("$.data.suggestedBasis").doesNotExist())
                .andExpect(jsonPath("$.data.suggestedType").doesNotExist());

        assertEquals("VERIFYING", reportStatus(reportId));
    }

    @Test
    void banFreezesEverythingAndReversalRestoresItem() throws Exception {
        Session seller = verifiedStudent("20269621");
        Session reporter = verifiedStudent("20269622");
        Item item = listedItem(seller.userId());
        String reportId = createReport(reporter, item, "FRAUD");
        Session auditor = auditor();
        Session admin = admin();

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/claim")
                                .header("Authorization", auditor.header()))
                .andExpect(status().isOk());

        // 封禁需二次确认
        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/sanction")
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                .header("Authorization", admin.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"type\":\"BAN\",\"basisItems\":\"BR-13\",\"reason\":\"诈骗成立\"}"))
                .andExpect(status().isConflict());

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/sanction")
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                .header("Authorization", admin.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"type\":\"BAN\",\"basisItems\":\"BR-13\",\"reason\":\"诈骗成立\",\"confirm\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SANCTIONED"));
        assertEquals("FROZEN", items.findById(item.getId()).orElseThrow().getStatus().name());
        for (String event : java.util.List.of("REPORT_SUBMITTED", "REPORT_SANCTIONED")) {
            var messages = db.queryForList("SELECT content FROM event_outbox WHERE aggregate_id=? AND recipient_id=? AND event_type=?",
                    String.class, reportId, seller.userId(), event);
            assertEquals(1, messages.size(), event);
            assertFalse(messages.get(0).contains(reporter.userId()));
        }
        assertEquals("BANNED", accountStatus(seller.userId()));

        // 封禁后仍可登录并申诉；同一处置只能申诉一次
        Session banned = login("20269621", "password123");
        mvc.perform(get("/api/me/sanctions").header("Authorization", banned.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].type").value("BAN"));
        mvc.perform(
                        post("/api/reports/" + reportId + "/appeal")
                                .header("Authorization", banned.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"商品描述属实，请求复核撤销处置。\"}"))
                .andExpect(status().isOk());
        mvc.perform(
                        post("/api/reports/" + reportId + "/appeal")
                                .header("Authorization", banned.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"再次申诉，应被拒绝。\"}"))
                .andExpect(status().isConflict());

        // 复核人不得为原执行人
        mvc.perform(
                        post("/api/admin/appeals/" + appealId(reportId) + "/review")
                                .header("Authorization", admin.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"upheld\":false,\"reason\":\"改判\",\"confirm\":true}"))
                .andExpect(status().isForbidden());

        Session secondAdmin = newAdmin("20269629");
        mvc.perform(
                        post("/api/admin/appeals/" + appealId(reportId) + "/review")
                                .header("Authorization", secondAdmin.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"upheld\":false,\"reason\":\"证据不足以认定诈骗\",\"confirm\":true}"))
                .andExpect(status().isOk());

        assertEquals("LISTED", items.findById(item.getId()).orElseThrow().getStatus().name());
        assertEquals("ACTIVE", accountStatus(seller.userId()));
        assertEquals("EFFECTIVE", reportStatus(reportId));
        Integer logs =
                db.queryForObject(
                        "SELECT count(*) FROM item_restore_log WHERE item_id=? AND sanction_id IS NOT NULL",
                        Integer.class,
                        item.getId());
        assertTrue(logs != null && logs >= 1);
    }

    private org.springframework.test.web.servlet.MvcResult command(String path, Session actor, String key, String body) throws Exception {
        var request = post(path).header("Authorization", actor.header()).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request).andReturn();
    }

    @Test
    void governanceCommandsReplayOriginalReceiptsAcrossConcurrentRequestsAndStateChanges() throws Exception {
        Session seller = verifiedStudent("20269851"), reporter = verifiedStudent("20269852"), admin = admin();
        Item item = listedItem(seller.userId());
        String body = mapper.writeValueAsString(Map.of("targetType", "ITEM", "targetId", item.getId(), "reportType", "FRAUD",
                "description", "商品实际与描述严重不一致，请协助核实。", "evidence", java.util.List.of(evidenceRow(reporter.userId()))));
        String path = "/api/reports";
        for (String invalid : new String[]{null, "has space", "x".repeat(129)})
            assertEquals(400, command(path, reporter, invalid, body).getResponse().getStatus());
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        String first;
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<String> submit = () -> {
                start.await();
                var response = command(path, reporter, "retry-submit", body).getResponse();
                assertEquals(200, response.getStatus());
                return response.getContentAsString();
            };
            var a = pool.submit(submit);
            var b = pool.submit(submit);
            start.countDown();
            first = a.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(first, b.get(15, java.util.concurrent.TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        String id = mapper.readTree(first).path("data").path("id").asText();
        mvc.perform(post("/api/admin/reports/" + id + "/claim").header("Authorization", admin.header())).andExpect(status().isOk());
        assertEquals(first, command(path, reporter, "retry-submit", body).getResponse().getContentAsString());
        assertEquals(409, command(path, reporter, "retry-submit", body.replace("FRAUD", "HARASSMENT")).getResponse().getStatus());
        String decision = mapper.writeValueAsString(Map.of("type", "WARNING", "basisItems", "BR-13", "reason", "核实举报材料后执行警告处置"));
        String route = "/api/admin/reports/" + id + "/sanction";
        assertEquals(400, command(route, admin, null, decision).getResponse().getStatus());
        var decided = command(route, admin, "retry-sanction", decision).getResponse();
        assertEquals(200, decided.getStatus());
        db.update("UPDATE report_ticket SET status='EFFECTIVE' WHERE id=?", id);
        var replay = command(route, admin, "retry-sanction", decision).getResponse();
        assertEquals(200, replay.getStatus());
        assertEquals(decided.getContentAsString(), replay.getContentAsString());
        assertEquals(409, command(route, admin, "retry-sanction", decision.replace("BR-13", "BR-14")).getResponse().getStatus());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM sanction WHERE report_id=?", Integer.class, id));
        db.update("UPDATE order_request SET expires_at=? WHERE actor_id=? AND request_key='retry-submit'", java.time.LocalDateTime.now().minusMinutes(1), reporter.userId());
        assertEquals(400, command(path, reporter, "retry-submit", body).getResponse().getStatus());
    }

    @Test
    void reportUsesEventDatesCurrentInventoryAndCategoryAndLimitsAuditorView() throws Exception {
        Session seller = verifiedStudent("20378001"), admin = admin(), auditor = auditor();
        Item item = listedItem(seller.userId());
        String category = "stats-test-category";
        db.update("INSERT INTO category(id,name,sort_order,active) VALUES(?,?,99,true)", category, "统计测试分类");
        db.update("UPDATE item SET category_id=?, created_at=TIMESTAMP '2022-05-01 12:00:00', listed_at=TIMESTAMP '2022-05-02 00:00:00' WHERE id=?", category, item.getId());
        db.update("INSERT INTO order_ticket(id,item_id,status,created_at,completed_at,paid_offline) VALUES('stats-completed',?,'COMPLETED',TIMESTAMP '2022-05-01 23:59:59',TIMESTAMP '2022-05-02 22:00:00',true)", item.getId());
        db.update("INSERT INTO order_ticket(id,item_id,status,created_at,cancelled_at,paid_offline) VALUES('stats-cancelled',?,'CANCELLED',TIMESTAMP '2022-05-01 00:00:00',TIMESTAMP '2022-05-03 00:00:00',false)", item.getId());
        String query = "?from=2022-05-02&to=2022-05-02&categoryId=" + category;
        String path = "/api/admin/statistics";
        mvc.perform(get(path + query).header("Authorization", admin.header())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.LISTED").value(1)).andExpect(jsonPath("$.data.items.newListings").value(1))
                .andExpect(jsonPath("$.data.orders.created").value(0)).andExpect(jsonPath("$.data.orders.completed").value(1))
                .andExpect(jsonPath("$.data.orders.cancelled").value(0)).andExpect(jsonPath("$.data.orders.total").value(2))
                .andExpect(jsonPath("$.data.users.verified").isNumber());
        mvc.perform(get(path + query).header("Authorization", auditor.header())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.review.reviewed").value(0)).andExpect(jsonPath("$.data.orders").doesNotExist())
                .andExpect(jsonPath("$.data.reports").doesNotExist()).andExpect(jsonPath("$.data.users").doesNotExist());
        String csv = mvc.perform(get(path + ".csv" + query).header("Authorization", admin.header())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(csv.contains("订单-completed,1"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM statistics_export_audit WHERE actor_id=? AND category_id=?", Integer.class, admin.userId(), category));
        mvc.perform(get(path + ".csv" + query).header("Authorization", auditor.header())).andExpect(status().isForbidden());
        mvc.perform(get(path + "?from=2022-05-03&to=2022-05-02").header("Authorization", admin.header())).andExpect(status().isBadRequest());
    }

    @Test
    void statisticsExportOnlyContainsAggregates() throws Exception {
        String csv =
                mvc.perform(
                                get("/api/admin/statistics.csv").header("Authorization", admin().header()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertTrue(csv.contains("举报"));
        assertTrue(csv.contains("处置"));
        assertFalse(csv.contains("20269621"), "统计导出不得包含举报人信息");
    }

    private Session newAdmin(String studentId) throws Exception {
        Session session = register(studentId);
        var account = users.findById(session.userId()).orElseThrow();
        users.save(account.markDemoVerified());
        db.update("UPDATE user_account SET role='ADMIN' WHERE id=?", session.userId());
        return login(studentId, "password123");
    }

    private String reportStatus(String reportId) {
        return db.queryForObject(
                "SELECT status FROM report_ticket WHERE id=?", String.class, reportId);
    }

    private String accountStatus(String userId) {
        return db.queryForObject(
                "SELECT account_status FROM user_account WHERE id=?", String.class, userId);
    }

    private String appealId(String reportId) {
        return db.queryForObject(
                "SELECT id FROM appeal WHERE report_id=?", String.class, reportId);
    }
}
