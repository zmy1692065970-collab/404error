package com.campus.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campus.trade.domain.*;
import com.campus.trade.repo.ItemImageRepository;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.security.JwtService;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class TradeRulesTests {

    @Autowired MockMvc mvc;

    @Autowired ObjectMapper mapper;

    @Autowired ItemRepository items;

    @Autowired OrderRepository orders;

    @Autowired OrderService orderService;

    @Autowired org.springframework.jdbc.core.JdbcTemplate db;

    private void assertTransition(String itemId, String previous, String next, String actor) {
        Integer count =
                db.queryForObject(
                        """
SELECT COUNT(*) FROM state_transition_log WHERE entity_type='ITEM' AND entity_id=?
    AND previous_state=? AND next_state=? AND actor_id=?
""",
                        Integer.class,
                        itemId,
                        previous,
                        next,
                        actor);
        assertEquals(1, count);
    }

    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired ItemImageRepository images;

    private record Session(String token, String userId, String studentId) {}

    private Session register(String studentId) throws Exception {
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "studentId",
                                studentId,
                                "nickname",
                                "测试" + studentId.substring(studentId.length() - 4),
                                "realName",
                                "测试用户",
                                "college",
                                "计算机学院",
                                "password",
                                "password123"));
        mvc.perform(
                        post("/api/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk());
        String response =
                mvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"studentId\":\""
                                                        + studentId
                                                        + "\",\"password\":\"password123\"}"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        JsonNode data = mapper.readTree(response).path("data");
        var account = users.findById(data.path("user").path("id").asText()).orElseThrow();
        users.save(account.markDemoVerified());
        return new Session(
                data.path("token").asText(), data.path("user").path("id").asText(), studentId);
    }

    @Test
    void restrictedAccountCannotStartTradeUsingAnEarlierToken() throws Exception {
        Session buyer = register("20269938");
        String header = "Bearer " + buyer.token();
        db.update(
                "UPDATE user_account SET account_status = 'RESTRICTED' WHERE id = ?",
                buyer.userId());
        mvc.perform(post("/api/orders").header("Authorization", header))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERM_DENIED"));
        mvc.perform(get("/api/orders").header("Authorization", header)).andExpect(status().isOk());
        db.update("UPDATE user_account SET account_status = 'BANNED' WHERE id = ?", buyer.userId());
        mvc.perform(get("/api/orders").header("Authorization", header))
                .andExpect(status().isForbidden());
        assertEquals(
                2,
                db.queryForObject(
                        "SELECT count(*) FROM permission_denial WHERE actor_id = ?",
                        Integer.class,
                        buyer.userId()));
    }

    private Item listedItem(String sellerId) {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("测试教材" + (System.nanoTime() % 10000));
        item.setDescription("用于集成测试的商品");
        item.setPrice(new BigDecimal("25.00"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item);
    }

    private String createOrder(Session buyer, String itemId) throws Exception {
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "itemId",
                                itemId,
                                "agreedDeliveryTime",
                                "2026-12-01T10:00:00",
                                "agreedDeliveryPlace",
                                "图书馆一楼"));
        String response =
                mvc.perform(
                                post("/api/orders")
                                        .header("Authorization", "Bearer " + buyer.token())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return mapper.readTree(response).path("data").path("id").asText();
    }

    @Test
    void draftIsPrivateAndReviewRequiresAReason() throws Exception {
        Session seller = register("20269921");
        Item item = listedItem(seller.userId());
        item.setStatus(ItemStatus.DRAFT);
        items.save(item);
        images.save(new ItemImage(item.getId(), "a".repeat(64), "image/png", 0));
        mvc.perform(get("/api/items/" + item.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/items").header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("DRAFT"));
        mvc.perform(
                        post("/api/items/" + item.getId() + "/submit")
                                .header("Authorization", "Bearer " + seller.token()))
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));
        var reviewer = users.findById(register("20269922").userId()).orElseThrow();
        reviewer.setRole(Role.AUDITOR);
        users.save(reviewer);
        String auditor = "Bearer " + jwt.token(reviewer);
        mvc.perform(
                        put("/api/review-queue/" + item.getId() + "/claim")
                                .header("Authorization", auditor))
                .andExpect(status().isOk());
        String route = "/api/admin/items/" + item.getId() + "/audit";
        mvc.perform(
                        post(route)
                                .header("Authorization", auditor)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        mapper.writeValueAsString(
                                                Map.of("approved", false, "rejectReason", "  "))))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        post(route)
                                .header("Authorization", auditor)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of("approved", true))))
                .andExpect(jsonPath("$.data.status").value("LISTED"));
    }

    @Test
    void duplicateReportWithin24HoursIsRejected() throws Exception {
        Session reporter = register("20269001");
        Session target = register("20269002");
        Item item = listedItem(target.userId());
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "reportedItemId",
                                item.getId(),
                                "reportType",
                                "虚假描述",
                                "description",
                                "商品描述与实际不符"));

        mvc.perform(
                        post("/api/reports")
                                .header("Authorization", "Bearer " + reporter.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk());

        mvc.perform(
                        post("/api/reports")
                                .header("Authorization", "Bearer " + reporter.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RULE_VIOLATION"));
    }

    @Test
    void sellerCanMarkOfflinePayment() throws Exception {
        Session seller = register("20269003");
        Session buyer = register("20269004");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());

        mvc.perform(
                        post("/api/orders/" + orderId + "/paid")
                                .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paidOffline").value(true));

        assertTrue(orders.findById(orderId).orElseThrow().isPaidOffline());
    }

    @Test
    void buyerCannotCancelAfterSellerConfirmed() throws Exception {
        Session seller = register("20269005");
        Session buyer = register("20269006");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());

        mvc.perform(
                        post("/api/orders/" + orderId + "/seller-confirm")
                                .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());

        mvc.perform(
                        post("/api/orders/" + orderId + "/cancel")
                                .header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RULE_VIOLATION"));
    }

    @Test
    void sellerRejectRecordsReasonAndRestoresItem() throws Exception {
        Session seller = register("20269007");
        Session buyer = register("20269008");
        Item item = listedItem(seller.userId());
        String orderId = createOrder(buyer, item.getId());

        assertTransition(item.getId(), "LISTED", "RESERVED", buyer.userId());
        String reject = mapper.writeValueAsString(Map.of("reason", "交付时间无法协调"));
        mvc.perform(
                        post("/api/orders/" + orderId + "/reject")
                                .header("Authorization", "Bearer " + seller.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(reject))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelReason").value("交付时间无法协调"));

        assertEquals(ItemStatus.LISTED, items.findById(item.getId()).orElseThrow().getStatus());
        assertTransition(item.getId(), "RESERVED", "LISTED", seller.userId());
    }

    @Test
    void expiredOrdersAreCancelledAutomatically() throws Exception {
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
        assertTransition(item.getId(), "RESERVED", "LISTED", "SYSTEM");
    }

    @Test
    void cancelledOrderCannotBeMarkedPaid() throws Exception {
        Session seller = register("20269011");
        Session buyer = register("20269012");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());
        mvc.perform(
                        post("/api/orders/" + orderId + "/cancel")
                                .header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isOk());

        mvc.perform(
                        post("/api/orders/" + orderId + "/paid")
                                .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void completingOrderRecordsSoldTransitionJustOnce() throws Exception {
        Session seller = register("20269021");
        Session buyer = register("20269022");
        Item item = listedItem(seller.userId());
        String id = createOrder(buyer, item.getId());
        orderService.sellerConfirm(seller.userId(), id);
        orderService.handover(
                seller.userId(),
                id,
                new com.campus.trade.api.HandoverRequest(LocalDateTime.now(), "图书馆"));
        orderService.complete(buyer.userId(), id);
        orderService.complete(buyer.userId(), id);
        assertTransition(item.getId(), "RESERVED", "SOLD", buyer.userId());
    }

    @Test
    void ordersListRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_FAIL"));
    }
}
