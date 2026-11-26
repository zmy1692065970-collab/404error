package com.campus.trade.notify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TC-通知-02「通道不可用时主业务仍成功、事件进入待补发队列、可补发成功」，
 * 对应 QA-11（失败恢复）、ADR-07、接口约定错误码 NOTIFY_FAIL、AT-10。
 *
 * <p>验证点：</p>
 * <ol>
 *   <li>退避生效：未到 nextAttemptAt 的事件不会被投递；</li>
 *   <li>失败一次 → RETRYING + 下次时间约 1 分钟后（1/5/30 分钟退避）；</li>
 *   <li>连续失败 3 次 → DEAD（待人工处理），lastError 记录 NOTIFY_FAIL；</li>
 *   <li>管理端手动补发 → DELIVERED，且站内信只生成一条；</li>
 *   <li>通知失败不影响已提交的交易数据（订单在、商品仍为已被预订）。</li>
 * </ol>
 *
 * <p>时间控制说明：本类故意把事件的下次投递时间放在<b>未来</b>，再用“未来参考时间”调用
 * {@link NotificationDispatcher#dispatchDue}，因此既不需要 sleep，也不会被后台补发任务抢先取走，
 * 断言可重复（Q-18：不得只记录成功那次）。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class S5OutboxRetryTests
{
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    OutboxEventRepository outbox;
    @Autowired
    NotificationRepository notifications;
    @Autowired
    NotificationDispatcher dispatcher;
    @Autowired
    NotificationChannelGate gate;

    /** 造一条只属于本用例的事件；dueAt 放在未来，避免被后台补发任务提前处理 */
    private OutboxEvent plannedEvent(String eventType, String recipientId, LocalDateTime dueAt)
    {
        OutboxEvent event = new OutboxEvent();
        event.setDedupeKey("TEST:" + eventType + ":" + UUID.randomUUID());
        event.setEventType(eventType);
        event.setTransitionCode("SMO-01-ST-19");
        event.setAggregateType("ORDER");
        event.setAggregateId("retry-test-" + UUID.randomUUID());
        event.setRecipientId(recipientId);
        event.setTitle("补发演练通知");
        event.setContent("补发演练内容");
        event.setPayload("test=true");
        event.setStatus(OutboxStatus.PENDING);
        event.setAttempts(0);
        event.setNextAttemptAt(dueAt);
        return outbox.save(event);
    }

    private OutboxEvent reload(String id)
    {
        return outbox.findById(id).orElseThrow();
    }

    /** 1) 未到 nextAttemptAt 的事件不会被投递（退避时间被尊重） */
    @Test
    void eventBeforeNextAttemptTimeIsNotDispatched()
    {
        LocalDateTime now = LocalDateTime.now();
        OutboxEvent event = plannedEvent("TEST_NOT_DUE", "user-not-due", now.plusMinutes(10));
        dispatcher.dispatchDue(now, 500);
        OutboxEvent after = reload(event.getId());
        assertEquals(OutboxStatus.PENDING, after.getStatus(), "未到期事件应保持待投递");
        assertEquals(0, after.getAttempts());
        assertEquals(0, notifications.countByRecipientId("user-not-due"), "未到期事件不应生成站内信");
    }

    /** 2) 投递失败一次 → RETRYING，下次时间约 1 分钟后，且没有生成站内信 */
    @Test
    void singleFailureSchedulesRetryInOneMinute()
    {
        LocalDateTime now = LocalDateTime.now();
        String type = "TEST_FAIL_ONCE";
        OutboxEvent event = plannedEvent(type, "user-retry-once", now.plusMinutes(30));
        gate.injectFailureFor(type, 1);

        dispatcher.dispatchDue(now.plusMinutes(31), 500);
        OutboxEvent after = reload(event.getId());
        assertEquals(OutboxStatus.RETRYING, after.getStatus(), "失败一次后应进入待补发");
        assertEquals(1, after.getAttempts());
        assertNotNull(after.getLastError());
        assertTrue(after.getLastError().startsWith("NOTIFY_FAIL"), "错误信息应标记为通知通道失败");
        long minutes = Duration.between(LocalDateTime.now(), after.getNextAttemptAt()).toMinutes();
        assertTrue(minutes >= 0 && minutes <= 2, "第一次退避应约为 1 分钟，实际 " + minutes + " 分钟");
        assertEquals(0, notifications.countByRecipientId("user-retry-once"), "失败时不应生成站内信");
    }

    /** 3) 连续 3 次失败 → DEAD（待人工处理） */
    @Test
    void threeFailuresMoveEventToManualQueue()
    {
        LocalDateTime now = LocalDateTime.now();
        String type = "TEST_FAIL_THREE";
        OutboxEvent event = plannedEvent(type, "user-dead-letter-only", now.plusMinutes(30));
        gate.injectFailureFor(type, 5);

        // 第一次
        dispatcher.dispatchDue(now.plusMinutes(31), 500);
        assertEquals(1, reload(event.getId()).getAttempts());
        assertEquals(OutboxStatus.RETRYING, reload(event.getId()).getStatus());

        // 第二次（参考时间推进到 1 分钟退避之后）
        dispatcher.dispatchDue(now.plusMinutes(32), 500);
        assertEquals(2, reload(event.getId()).getAttempts());
        assertEquals(OutboxStatus.RETRYING, reload(event.getId()).getStatus());

        // 第三次（参考时间推进到 5 分钟退避之后）→ 达到上限
        dispatcher.dispatchDue(now.plusMinutes(33), 500);
        OutboxEvent dead = reload(event.getId());
        assertEquals(3, dead.getAttempts());
        assertEquals(OutboxStatus.DEAD, dead.getStatus(), "3 次失败后应进入待人工处理");
        assertTrue(dead.getLastError().contains("NOTIFY_FAIL"));
        assertEquals(0, notifications.countByRecipientId("user-dead-letter-only"));
    }

    /** 4) 管理端手动补发 DEAD 事件 → 投递成功，且重复补发不重复生成站内信 */
    @Test
    void adminRetryDeliversDeadEventOnlyOnce() throws Exception
    {
        LocalDateTime now = LocalDateTime.now();
        String type = "TEST_RETRY_ADMIN";
        OutboxEvent event = plannedEvent(type, "user-manual-retry", now.plusMinutes(30));
        gate.injectFailureFor(type, 5);
        dispatcher.dispatchDue(now.plusMinutes(31), 500);
        dispatcher.dispatchDue(now.plusMinutes(32), 500);
        dispatcher.dispatchDue(now.plusMinutes(33), 500);
        assertEquals(OutboxStatus.DEAD, reload(event.getId()).getStatus());

        gate.reset();
        String adminToken = login("90000001", "admin123");
        mvc.perform(post("/api/admin/notifications/outbox/" + event.getId() + "/retry")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DELIVERED"));
        assertEquals(1, notifications.countByRecipientId("user-manual-retry"), "手动补发后应恰好生成一条站内信");

        // 再补发一次：消费者幂等，不重复生成
        mvc.perform(post("/api/admin/notifications/outbox/" + event.getId() + "/retry")
                .header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        assertEquals(1, notifications.countByRecipientId("user-manual-retry"));
    }

    /** 非管理员不能操作补发队列（ADR-09：管理端接口只对 ADMIN 开放） */
    @Test
    void outboxQueueRequiresAdmin() throws Exception
    {
        String studentToken = registerOnly("24600603");
        mvc.perform(get("/api/admin/notifications/outbox").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/notifications/stats").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
    }

    /** 5) 通知通道故障不影响已提交的交易：订单在、商品仍为已被预订 */
    @Test
    void notificationFailureDoesNotAffectCommittedTrade() throws Exception
    {
        String sellerToken = registerOnly("24600601");
        String buyerToken = registerOnly("24600602");
        String itemId = listedItemAs(sellerToken);
        gate.injectFailureFor(NotificationTemplates.ORDER_CREATED, 3);
        String response = mvc.perform(post("/api/orders").header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":\"" + itemId + "\",\"agreedDeliveryTime\":\"2026-12-01T10:00:00\",\"agreedDeliveryPlace\":\"图书馆一楼\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode order = mapper.readTree(response).path("data");
        assertTrue(!order.path("id").asText().isBlank(), "下单本身必须成功");

        dispatcher.dispatchDue(LocalDateTime.now(), 500);
        // 商品仍是被预订、订单仍存在：通知失败没有回滚交易
        String listed = mvc.perform(get("/api/items/" + itemId)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals("RESERVED", mapper.readTree(listed).path("data").path("status").asText());
        gate.reset();
    }

    // ---------------------------------------------------------------- 辅助

    private String login(String studentId, String password) throws Exception
    {
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(response).path("data").path("token").asText();
    }

    /** 注册并返回 token（学号前缀 2460 避免与其它测试冲突） */
    private String registerOnly(String studentId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of("studentId", studentId, "nickname", "重试" + studentId.substring(studentId.length() - 4),
                "realName", "重试测试", "college", "计算机学院", "password", "password123"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        return login(studentId, "password123");
    }

    /** 以卖家身份发布 → 提交审核 → 审核员通过，返回商品 id（走真实接口，顺便验证审核通知链路） */
    private String listedItemAs(String sellerToken) throws Exception
    {
        String createBody = mapper.writeValueAsString(Map.of("categoryId", "cat-textbook", "title", "重试测试教材" + System.nanoTime() % 10000,
                "description", "用于补发演练的商品", "price", 25.00, "itemCondition", "LIKE_NEW", "deliveryMethod", "IN_PERSON"));
        String created = mvc.perform(post("/api/items").header("Authorization", "Bearer " + sellerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String itemId = mapper.readTree(created).path("data").path("id").asText();
        mvc.perform(post("/api/items/" + itemId + "/submit").header("Authorization", "Bearer " + sellerToken)).andExpect(status().isOk());
        String auditorToken = login("90000002", "audit123");
        mvc.perform(post("/api/admin/items/" + itemId + "/audit").header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true,\"rejectReason\":\"\"}"))
                .andExpect(status().isOk());
        return itemId;
    }
}
