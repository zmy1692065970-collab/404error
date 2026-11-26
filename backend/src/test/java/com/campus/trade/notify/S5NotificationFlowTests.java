package com.campus.trade.notify;

import com.campus.trade.domain.DeliveryMethod;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemCondition;
import com.campus.trade.domain.ItemStatus;
import com.campus.trade.domain.OrderStatus;
import com.campus.trade.domain.OrderTicket;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import com.campus.trade.service.OrderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TC-通知-01「通知全链路」：业务动作 → 事件落 outbox → 投递成站内信 → 未读数 → 标记已读，
 * 以及 AT-10「消息重复处理不重复生成站内信」、AT-11「非本人不能读他人通知」、
 * EX-06「定时任务触发的转换（超时取消）也能产生通知」。
 *
 * <p>环境：demo profile + H2 内存库（与其他测试类共用同一个 Spring 上下文），
 * 每个用例现注册独立学号，避免相互影响。</p>
 *
 * <p>关于 {@link #deliverAll()}：S5 同时有两条采集路径（AOP 实时旁路 + 定时扫描补偿），
 * 定时扫描在测试期间也会运行，因此“投递”是最终一致的。测试用有限次数的投递循环来断言
 * “在有限步内送达”，而不是假设某个瞬时状态；这既符合 QA-11 的可重试语义，也避免与后台任务抢时序。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class S5NotificationFlowTests
{
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    ItemRepository items;
    @Autowired
    OrderRepository orders;
    @Autowired
    OrderService orderService;
    @Autowired
    OutboxEventRepository outbox;
    @Autowired
    NotificationRepository notifications;
    @Autowired
    NotificationDispatcher dispatcher;
    @Autowired
    StateChangeScannerJob scannerJob;

    private record Session(String token, String userId, String studentId)
    {
    }

    /**
     * 反复投递到没有到期事件为止（最多 5 轮），用于断言“最终会送达”。
     *
     * @return 累计投递成功条数
     */
    private int deliverAll()
    {
        int delivered = 0;
        for (int round = 0; round < 5; round++)
        {
            NotificationDispatcher.DispatchReport report = dispatcher.dispatchDue(LocalDateTime.now(), 500);
            delivered += report.delivered();
            if (report.picked() == 0)
                break;
            try
            {
                Thread.sleep(30);
            }
            catch (InterruptedException ex)
            {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return delivered;
    }

    /** 注册并登录一个测试用户 */
    private Session register(String studentId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of("studentId", studentId, "nickname", "通知" + studentId.substring(studentId.length() - 4),
                "realName", "通知测试", "college", "计算机学院", "password", "password123"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode data = mapper.readTree(response).path("data");
        return new Session(data.path("token").asText(), data.path("user").path("id").asText(), studentId);
    }

    private String login(String studentId, String password) throws Exception
    {
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(response).path("data").path("token").asText();
    }

    /** 直接造一件“已上架”商品，专注验证通知链路 */
    private Item listedItem(String sellerId)
    {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("通知测试教材" + System.nanoTime() % 10000);
        item.setDescription("用于通知链路测试的商品");
        item.setPrice(new BigDecimal("25.00"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item);
    }

    /** 买家下单，返回订单 id */
    private String createOrder(Session buyer, String itemId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of("itemId", itemId, "agreedDeliveryTime", "2026-12-01T10:00:00",
                "agreedDeliveryPlace", "图书馆一楼"));
        String response = mvc.perform(post("/api/orders").header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(response).path("data").path("id").asText();
    }

    /** 某项通知在该接收人下出现的次数（按模板 + 业务对象过滤） */
    private long countOf(Session owner, String templateCode, String refId)
    {
        return notifications.findByRecipientIdOrderByCreatedAtDesc(owner.userId(), PageRequest.of(0, 200)).getContent().stream()
                .filter(n -> templateCode.equals(n.getTemplateCode()) && refId.equals(n.getRefId()))
                .count();
    }

    /**
     * 下单成功后，卖家应收到「您有新的订单待确认」站内通知；
     * 未读数随之增加，标记已读后未读数归零且重复标记幂等。
     */
    @Test
    void orderCreateDeliversInAppNotificationToSeller() throws Exception
    {
        Session seller = register("24600501");
        Session buyer = register("24600502");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());

        // 1) 事务提交后事件已落 outbox（实时旁路采集）
        String dedupeKey = NotificationDraft.key(NotificationTemplates.ORDER_CREATED, orderId, seller.userId(), null);
        assertTrue(outbox.existsByDedupeKey(dedupeKey), "下单后应在 event_outbox 中看到 ORDER_CREATED 事件");

        // 2) 补发任务把事件投递成站内信（可能已由后台补发任务投递，故只断言“最终已送达”）
        deliverAll();
        assertEquals(1, countOf(seller, NotificationTemplates.ORDER_CREATED, orderId), "卖家应恰好收到一条下单通知");

        // 3) 未读数 + 列表可见（API-24）
        mvc.perform(get("/api/notifications/unread-count").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        String listBody = mvc.perform(get("/api/notifications?page=1&pageSize=20").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode data = mapper.readTree(listBody).path("data");
        assertTrue(data.path("unread").asLong() >= 1, "未读数应大于 0");
        JsonNode target = null;
        for (JsonNode row : data.path("items"))
            if (orderId.equals(row.path("refId").asText()) && NotificationTemplates.ORDER_CREATED.equals(row.path("templateCode").asText()))
                target = row;
        assertNotNull(target, "列表里应能看到该订单的通知");
        assertTrue(target.path("content").asText().contains("24 小时"), "通知正文应提示确认时限");
        assertTrue(target.path("transitionCode").asText().startsWith("SMO-01-ST-"), "通知应带 V2.5 状态转换编号");
        String notificationId = target.path("id").asText();

        // 4) 标记已读：未读数减少、重复标记幂等
        long unreadBefore = data.path("unread").asLong();
        mvc.perform(put("/api/notifications/" + notificationId + "/read").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.read").value(true));
        mvc.perform(put("/api/notifications/" + notificationId + "/read").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.read").value(true));
        String afterBody = mvc.perform(get("/api/notifications/unread-count").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(unreadBefore - 1, mapper.readTree(afterBody).path("data").path("unread").asLong(),
                "标记一条已读后未读数应恰好减一");
    }

    /** 他人不能标记我的通知（对象级鉴权，ADR-09 / AT-11） */
    @Test
    void cannotMarkOthersNotificationAsRead() throws Exception
    {
        Session seller = register("24600503");
        Session buyer = register("24600504");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        deliverAll();
        String notificationId = notifications.findByRecipientIdOrderByCreatedAtDesc(seller.userId(), PageRequest.of(0, 100))
                .getContent().stream()
                .filter(n -> orderId.equals(n.getRefId()) && NotificationTemplates.ORDER_CREATED.equals(n.getTemplateCode()))
                .findFirst().orElseThrow().getId();

        // 买家拿卖家的通知 id 去标记已读：查不到（404，不泄露存在性）
        mvc.perform(put("/api/notifications/" + notificationId + "/read").header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(3));
        assertTrue(!notifications.findByIdAndRecipientId(notificationId, seller.userId()).orElseThrow().isReadFlag());
    }

    /** AT-10：同一事件被重复投递时，站内信不会重复生成 */
    @Test
    void repeatedDispatchDoesNotDuplicateNotification() throws Exception
    {
        Session seller = register("24600505");
        Session buyer = register("24600506");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        deliverAll();
        assertEquals(1, countOf(seller, NotificationTemplates.ORDER_CREATED, orderId));

        // 人为把事件放回待投递，模拟“消息重复处理 / 任务重启后重放”
        String dedupeKey = NotificationDraft.key(NotificationTemplates.ORDER_CREATED, orderId, seller.userId(), null);
        OutboxEvent event = outbox.findAll().stream().filter(e -> dedupeKey.equals(e.getDedupeKey())).findFirst().orElseThrow();
        event.setStatus(OutboxStatus.PENDING);
        event.setNextAttemptAt(LocalDateTime.now().minusSeconds(1));
        outbox.save(event);

        deliverAll();
        assertEquals(1, countOf(seller, NotificationTemplates.ORDER_CREATED, orderId),
                "重复投递后站内信仍应只有一条（消费者幂等）");
    }

    /** EX-06：定时任务触发的转换（24 小时超时取消，SMO-01-ST-18）也要产生通知，扫描补偿补采 */
    @Test
    void timeoutCancelIsCompensatedByScannerAndNotifiesBothParties() throws Exception
    {
        Session seller = register("24600507");
        Session buyer = register("24600508");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        deliverAll();

        // 把订单创建时间调到 25 小时前，触发 S3 的超时取消任务
        OrderTicket order = orders.findById(orderId).orElseThrow();
        order.setCreatedAt(LocalDateTime.now().minusHours(25));
        orders.save(order);
        assertTrue(orderService.cancelExpired() >= 1);
        assertEquals(OrderStatus.CANCELLED, orders.findById(orderId).orElseThrow().getStatus());
        assertEquals(ItemStatus.LISTED, items.findById(item.getId()).orElseThrow().getStatus(), "取消后商品应恢复在售");

        // 扫描补偿把“定时任务直接改库”的转换补成通知
        assertNotNull(scannerJob.scanOnce());
        deliverAll();
        assertEquals(1, countOf(buyer, NotificationTemplates.ORDER_CANCELLED, orderId), "买家应收到取消通知");
        assertEquals(1, countOf(seller, NotificationTemplates.ORDER_CANCELLED, orderId), "卖家应收到取消通知（超时取消通知双方）");
    }

    /** 未登录不能读取通知（与订单列表同样的 403 口径） */
    @Test
    void notificationsRequireAuthentication() throws Exception
    {
        mvc.perform(get("/api/notifications")).andExpect(status().isForbidden());
        mvc.perform(get("/api/notifications/unread-count")).andExpect(status().isForbidden());
    }

    /**
     * 商品提交审核 → 审核驳回 → 重新提交：卖家分别收到「已提交审核」「未通过审核（含理由）」「已提交审核」，
     * 且重新提交不会被去重键吃掉（状态指纹参与去重）。
     */
    @Test
    void itemSubmitAndAuditNotifySellerAcrossResubmission() throws Exception
    {
        Session seller = register("24600509");
        String createBody = mapper.writeValueAsString(Map.of("categoryId", "cat-textbook",
                "title", "审核通知测试" + System.nanoTime() % 10000, "description", "用于审核通知测试的商品",
                "price", 25.00, "itemCondition", "LIKE_NEW", "deliveryMethod", "IN_PERSON"));
        String created = mvc.perform(post("/api/items").header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String itemId = mapper.readTree(created).path("data").path("id").asText();
        mvc.perform(post("/api/items/" + itemId + "/submit").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());
        deliverAll();
        assertEquals(1, countOf(seller, NotificationTemplates.ITEM_SUBMITTED, itemId), "提交审核后卖家应收到通知");

        // 审核员驳回，理由必须对卖家可见（DD-28）
        String auditorToken = login("90000002", "audit123");
        mvc.perform(post("/api/admin/items/" + itemId + "/audit").header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\":false,\"rejectReason\":\"图片与描述不符\"}"))
                .andExpect(status().isOk());
        deliverAll();
        assertEquals(1, countOf(seller, NotificationTemplates.ITEM_REJECTED, itemId), "驳回后卖家应收到通知");
        String rejectedContent = notifications.findByRecipientIdOrderByCreatedAtDesc(seller.userId(), PageRequest.of(0, 200))
                .getContent().stream()
                .filter(n -> NotificationTemplates.ITEM_REJECTED.equals(n.getTemplateCode()) && itemId.equals(n.getRefId()))
                .findFirst().orElseThrow().getContent();
        assertTrue(rejectedContent.contains("图片与描述不符"), "驳回理由必须出现在通知里");

        // 修改后重新提交：产生新的「已提交审核」通知（ST-05 不被去重键吞掉）
        mvc.perform(post("/api/items/" + itemId + "/submit").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());
        deliverAll();
        assertEquals(2, countOf(seller, NotificationTemplates.ITEM_SUBMITTED, itemId),
                "重新提交后应再产生一条通知（重复提交同一状态才应被去重）");
    }

    /**
     * 完整交易闭环的通知：下单（卖家）→ 卖家确认（买家）→ 登记交付（买家）→ 确认收货（双方），
     * 对应 SMO-01-ST-14 / ST-15 / ST-19 与 FR-07-01。
     */
    @Test
    void fullTradeChainDeliversNotificationsToBothParties() throws Exception
    {
        Session seller = register("24600510");
        Session buyer = register("24600511");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        deliverAll();
        assertEquals(1, countOf(seller, NotificationTemplates.ORDER_CREATED, orderId));

        mvc.perform(post("/api/orders/" + orderId + "/seller-confirm").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());
        deliverAll();
        assertEquals(1, countOf(buyer, NotificationTemplates.ORDER_ACCEPTED, orderId), "卖家确认后买家应收到通知");

        mvc.perform(post("/api/orders/" + orderId + "/handover").header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actualDeliveryTime\":\"2026-12-02T15:00:00\",\"deliveryPlace\":\"图书馆一楼\"}"))
                .andExpect(status().isOk());
        deliverAll();
        assertEquals(1, countOf(buyer, NotificationTemplates.ORDER_HANDOVER_RECORDED, orderId), "登记交付后买家应收到通知");

        mvc.perform(post("/api/orders/" + orderId + "/complete").header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isOk());
        deliverAll();
        assertEquals(1, countOf(buyer, NotificationTemplates.ORDER_COMPLETED, orderId), "完成后买家应收到通知");
        assertEquals(1, countOf(seller, NotificationTemplates.ORDER_COMPLETED, orderId), "完成后卖家应收到通知");
    }
}
