package com.campus.trade;

import com.campus.trade.domain.*;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import com.campus.trade.service.OrderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 交易规则集成测试：用 MockMvc 走真实的 HTTP 层与安全链，逐条覆盖需求里的关键约束——
 * 举报去重、线下收款、取消时机、卖家拒绝、超时自动取消、评价与鉴权。
 * 每个用例都新建独立学号的学生，避免相互影响。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class TradeRulesTests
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
    private record Session(String token, String userId, String studentId)
    {
    }

    /** 注册并登录一个测试用户，返回 token 与用户 id；后续请求靠它带鉴权头 */
    private Session register(String studentId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of("studentId", studentId, "nickname", "测试" + studentId.substring(studentId.length() - 4), "realName", "测试用户", "college", "计算机学院", "password", "password123"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"studentId\":\"" + studentId + "\",\"password\":\"password123\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode data = mapper.readTree(response).path("data");
        return new Session(data.path("token").asText(), data.path("user").path("id").asText(), studentId);
    }

    /** 直接造一个 LISTED 状态的商品（绕过审核流程，专注测订单规则） */
    private Item listedItem(String sellerId)
    {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("测试教材" + System.nanoTime() % 10000);
        item.setDescription("用于集成测试的商品");
        item.setPrice(new BigDecimal("25.00"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item);
    }

    /** 以买家身份下单，返回订单 id */
    private String createOrder(Session buyer, String itemId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of("itemId", itemId, "agreedDeliveryTime", "2026-12-01T10:00:00", "agreedDeliveryPlace", "图书馆一楼"));
        String response = mvc.perform(post("/api/orders").header("Authorization", "Bearer " + buyer.token()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(response).path("data").path("id").asText();
    }

    /** 同一人对同一商品 24 小时内二次举报应被拒绝（400 / code=1） */
    @Test
    void duplicateReportWithin24HoursIsRejected() throws Exception
    {
        Session reporter = register("20269001");
        Session target = register("20269002");
        Item item = listedItem(target.userId());
        String body = mapper.writeValueAsString(Map.of("reportedItemId", item.getId(), "reportType", "虚假描述", "description", "商品描述与实际不符"));
        mvc.perform(post("/api/reports").header("Authorization", "Bearer " + reporter.token()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mvc.perform(post("/api/reports").header("Authorization", "Bearer " + reporter.token()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(1));
    }

    /** 卖家可登记线下已收款，订单上的 paidOffline 变为 true */
    @Test
    void sellerCanMarkOfflinePayment() throws Exception
    {
        Session seller = register("20269003");
        Session buyer = register("20269004");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());
        mvc.perform(post("/api/orders/" + orderId + "/paid").header("Authorization", "Bearer " + seller.token())).andExpect(status().isOk()).andExpect(jsonPath("$.data.paidOffline").value(true));
        assertTrue(orders.findById(orderId).orElseThrow().isPaidOffline());
    }

    /** 卖家确认后买家不能再取消订单 */
    @Test
    void buyerCannotCancelAfterSellerConfirmed() throws Exception
    {
        Session seller = register("20269005");
        Session buyer = register("20269006");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());
        mvc.perform(post("/api/orders/" + orderId + "/seller-confirm").header("Authorization", "Bearer " + seller.token())).andExpect(status().isOk());
        mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", "Bearer " + buyer.token())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(1));
    }

    /** 卖家拒绝订单：记录理由，订单取消，商品恢复在售 */
    @Test
    void sellerRejectRecordsReasonAndRestoresItem() throws Exception
    {
        Session seller = register("20269007");
        Session buyer = register("20269008");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        String reject = mapper.writeValueAsString(Map.of("reason", "  交付时间无法协调  "));
        mvc.perform(post("/api/orders/" + orderId + "/reject").header("Authorization", "Bearer " + seller.token()).contentType(MediaType.APPLICATION_JSON).content(reject)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELLED")).andExpect(jsonPath("$.data.cancelReason").value("交付时间无法协调"));
        OrderTicket saved = orders.findById(orderId).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, saved.getStatus());
        assertEquals("交付时间无法协调", saved.getCancelReason());
        assertEquals(ItemStatus.LISTED, items.findById(item.getId()).orElseThrow().getStatus());
    }

    @Test
    void sellerConfirmationKeepsBuyerDeliveryDetailsOnBaseline() throws Exception
    {
        Session seller = register("20269111");
        Session buyer = register("20269112");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        String proposal = mapper.writeValueAsString(Map.of("agreedDeliveryTime", "2026-12-02T14:00:00",
                "agreedDeliveryPlace", "教学楼南门"));
        mvc.perform(post("/api/orders/" + orderId + "/seller-confirm")
                .header("Authorization", "Bearer " + seller.token())
                .contentType(MediaType.APPLICATION_JSON).content(proposal)).andExpect(status().isOk());
        OrderTicket saved = orders.findById(orderId).orElseThrow();
        assertEquals(OrderStatus.PENDING_HANDOVER, saved.getStatus());
        assertEquals(LocalDateTime.parse("2026-12-01T10:00:00"), saved.getAgreedDeliveryTime());
        assertEquals("图书馆一楼", saved.getAgreedDeliveryPlace());
        assertEquals(ItemStatus.RESERVED, items.findById(item.getId()).orElseThrow().getStatus());
    }

    /** 已被冻结的商品即使对应订单取消，也不能恢复到公开货架。 */
    @Test
    void rejectionDoesNotRelistFrozenItem() throws Exception {
        Session seller = register("20269121");
        Session buyer = register("20269122");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        Item reserved = items.findById(item.getId()).orElseThrow();
        assertEquals(ItemStatus.RESERVED, reserved.getStatus());
        reserved.setStatus(ItemStatus.FROZEN);
        items.save(reserved);

        orderService.reject(seller.userId(), orderId, "商品已被冻结");

        assertEquals(OrderStatus.CANCELLED, orders.findById(orderId).orElseThrow().getStatus());
        assertEquals(ItemStatus.FROZEN, items.findById(item.getId()).orElseThrow().getStatus());
    }

    /** 创建时间超过 24 小时的待确认订单会被定时任务取消，并释放商品 */
    @Test
    void expiredOrdersAreCancelledAutomatically() throws Exception
    {
        Session seller = register("20269009");
        Session buyer = register("20269010");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());
        OrderTicket order = orders.findById(orderId).orElseThrow();
        order.setCreatedAt(LocalDateTime.now().minusHours(25));
        orders.save(order);
        assertTrue(orderService.cancelExpired() >= 1);
        assertEquals(OrderStatus.CANCELLED, orders.findById(orderId).orElseThrow().getStatus());
        assertEquals(ItemStatus.LISTED, items.findById(item.getId()).orElseThrow().getStatus());
    }

    /** 已取消的订单不能被标记为已收款 */
    @Test
    void cancelledOrderCannotBeMarkedPaid() throws Exception
    {
        Session seller = register("20269011");
        Session buyer = register("20269012");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());
        mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", "Bearer " + buyer.token())).andExpect(status().isOk());
        mvc.perform(post("/api/orders/" + orderId + "/paid").header("Authorization", "Bearer " + seller.token())).andExpect(status().isBadRequest());
    }

    /** 未登录访问订单列表应被拒绝（403） */
    @Test
    void ordersListRequiresAuthentication() throws Exception
    {
        mvc.perform(get("/api/orders")).andExpect(status().isForbidden());
    }

    @Test
    void failedSellerRejectionPreservesOrderAndReservation() throws Exception
    {
        Session seller = register("20269101");
        Session buyer = register("20269102");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());

        // Call the service directly so the DTO validator cannot mask its guards.
        assertThrows(SecurityException.class,
                () -> orderService.reject(buyer.userId(), orderId, "Schedule conflict"));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.reject(seller.userId(), orderId, "   "));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.reject(seller.userId(), orderId, null));
        OrderTicket pending = orders.findById(orderId).orElseThrow();
        assertEquals(OrderStatus.PENDING_SELLER_CONFIRM, pending.getStatus());
        assertNull(pending.getCancelReason());
        assertEquals(ItemStatus.RESERVED, items.findById(item.getId()).orElseThrow().getStatus());

        orderService.sellerConfirm(seller.userId(), orderId);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.reject(seller.userId(), orderId, "Schedule conflict"));
        OrderTicket confirmed = orders.findById(orderId).orElseThrow();
        assertEquals(OrderStatus.PENDING_HANDOVER, confirmed.getStatus());
        assertNull(confirmed.getCancelReason());
        assertEquals(ItemStatus.RESERVED, items.findById(item.getId()).orElseThrow().getStatus());
    }
}
