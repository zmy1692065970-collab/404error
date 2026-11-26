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
import java.util.Map;

/** S4 举报、处置、申诉与恢复的端到端回归。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class GovernanceTests {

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
        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/request-evidence")
                                .header("Authorization", auditor.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.evidenceDeadline").isNotEmpty());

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
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/claim")
                                .header("Authorization", auditor.header()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFYING"));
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
                                .header("Authorization", auditor.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"type\":\"BAN\",\"basisItems\":\"BR-13\",\"reason\":\"诈骗\",\"confirm\":true}"))
                .andExpect(status().isForbidden());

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
                                .header("Authorization", admin.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"type\":\"BAN\",\"basisItems\":\"BR-13\",\"reason\":\"诈骗成立\"}"))
                .andExpect(status().isConflict());

        mvc.perform(
                        post("/api/admin/reports/" + reportId + "/sanction")
                                .header("Authorization", admin.header())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"type\":\"BAN\",\"basisItems\":\"BR-13\",\"reason\":\"诈骗成立\",\"confirm\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SANCTIONED"));
        assertEquals("FROZEN", items.findById(item.getId()).orElseThrow().getStatus().name());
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
