package com.campus.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campus.trade.domain.*;
import com.campus.trade.repo.AuditRepository;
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

    @Autowired com.campus.trade.repo.ReviewRepository reviews;
    @Autowired AuditRepository audits;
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

    @Test
    void searchUsesStoredDescriptionFiltersAndPriceOrder() throws Exception {
        Session seller = register("20269810");
        Item lower = listedItem(seller.userId());
        Item higher = listedItem(seller.userId());
        Item draft = listedItem(seller.userId());
        Review rating = new Review();
        rating.setRevieweeId(seller.userId());
        rating.setRating(4);
        reviews.save(rating);
        for (Item item : java.util.List.of(lower, higher, draft)) {
            item.setDescription("S2-SEARCH-FIXTURE");
        }
        higher.setPrice(new BigDecimal("36.50"));
        draft.setStatus(ItemStatus.DRAFT);
        items.saveAll(java.util.List.of(lower, higher, draft));
        mvc.perform(get("/api/items").param("q", "s2-search-fixture").param("sort", "priceDesc"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(higher.getId()))
                .andExpect(jsonPath("$.data[0].sellerReviewCount").value(1))
                .andExpect(jsonPath("$.data[0].sellerAverageRating").value(4.0));
        mvc.perform(get("/api/items").param("q", "s2-search-fixture").param("minPrice", "36.50")
                        .param("maxPrice", "36.50").param("category", "cat-textbook")
                        .param("condition", "LIKE_NEW").param("delivery", "IN_PERSON"))
                .andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(get("/api/items").param("minPrice", "50").param("maxPrice", "10"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void favoritesSurviveReloadAndHideNonpublicItemDetails() throws Exception {
        Session seller = register("20269811");
        Session buyer = register("20269812");
        Item item = listedItem(seller.userId());
        String token = "Bearer " + buyer.token();
        String bookmark = "/api/items/" + item.getId() + "/favorite";
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(bookmark).header("Authorization", token)).andExpect(status().isOk());
            mvc.perform(get("/api/me/favorites").header("Authorization", token))
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0].item.title").value(item.getTitle()));
        }
        item.setStatus(ItemStatus.DELISTED);
        items.save(item);
        mvc.perform(get("/api/me/favorites").header("Authorization", token))
                .andExpect(jsonPath("$.data[0].status").value("DELISTED"))
                .andExpect(jsonPath("$.data[0].item").doesNotExist());
        mvc.perform(get("/api/items/" + item.getId()).header("Authorization", token))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/me/favorites").header("Authorization", "Bearer " + seller.token()))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete(bookmark).header("Authorization", token)).andExpect(status().isOk());
        mvc.perform(get("/api/me/favorites").header("Authorization", token))
                .andExpect(jsonPath("$.data.length()").value(0));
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
                                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                        .header("Authorization", "Bearer " + buyer.token())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return mapper.readTree(response).path("data").path("id").asText();
    }

    @Test
    void marketAndOrdersShowStoredPublicProfilesAndApproval() throws Exception {
        Session seller = register("20269861");
        Session buyer = register("20269862");
        Item item = listedItem(seller.userId());
        mvc.perform(get("/api/items").param("q", item.getTitle()))
                .andExpect(jsonPath("$.data[0].sellerNickname").value("测试9861"))
                .andExpect(jsonPath("$.data[0].sellerCollege").value("计算机学院"))
                .andExpect(jsonPath("$.data[0].studentId").doesNotExist());
        mvc.perform(get("/api/items/" + item.getId()))
                .andExpect(jsonPath("$.data.lastApprovedAt").doesNotExist());
        AuditRecord audit = new AuditRecord();
        audit.setItemId(item.getId());
        audit.setAuditorId(seller.userId());
        audit.setApproved(true);
        audit.setCreatedAt(LocalDateTime.of(2026, 10, 1, 10, 30));
        audits.save(audit);
        mvc.perform(get("/api/items/" + item.getId()))
                .andExpect(jsonPath("$.data.lastApprovedAt").value("2026-10-01T10:30:00"))
                .andExpect(jsonPath("$.data.sellerNickname").value("测试9861"));
        createOrder(buyer, item.getId());
        mvc.perform(get("/api/orders").header("Authorization", "Bearer " + buyer.token()))
                .andExpect(jsonPath("$.data[0].buyerNickname").value("测试9862"))
                .andExpect(jsonPath("$.data[0].sellerNickname").value("测试9861"))
                .andExpect(jsonPath("$.data[0].agreedDeliveryPlace").value("图书馆一楼"))
                .andExpect(jsonPath("$.data[0].paidOffline").value(false));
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
        long submittedVersion = items.findById(item.getId()).orElseThrow().getVersion();
        mvc.perform(
                        put("/api/review-queue/" + item.getId() + "/claim")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(Map.of("expectedVersion", submittedVersion)))
                                .header("Authorization", auditor))
                .andExpect(status().isOk());
        long claimedVersion = items.findById(item.getId()).orElseThrow().getVersion();
        String route = "/api/admin/items/" + item.getId() + "/audit";
        mvc.perform(
                        post(route)
                                .header("Authorization", auditor)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        mapper.writeValueAsString(
                                                Map.of("approved", false, "rejectReason", "  ", "expectedVersion", claimedVersion))))
                .andExpect(status().isBadRequest());
        mvc.perform(post(route).header("Authorization", auditor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("approved", true))))
                .andExpect(status().isBadRequest());
        mvc.perform(post(route).header("Authorization", auditor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("approved", true, "expectedVersion", submittedVersion))))
                .andExpect(status().isConflict());
        mvc.perform(post(route).header("Authorization", auditor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("approved", true, "expectedVersion", claimedVersion))))
                .andExpect(jsonPath("$.data.status").value("LISTED"));
    }

    @Test
    void duplicateReportWithin24HoursIsRejected() throws Exception {
        Session reporter = register("20269001");
        Session target = register("20269002");
        users.save(users.findById(reporter.userId()).orElseThrow().markDemoVerified());
        Item item = listedItem(target.userId());
        String evidence = "ev-" + System.nanoTime();
        db.update(
                "INSERT INTO report_evidence (id, uploader_id, object_key, created_at) VALUES (?,?,?,now())",
                evidence,
                reporter.userId(),
                reporter.userId() + "/" + evidence + ".png");
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "targetType",
                                "ITEM",
                                "targetId",
                                item.getId(),
                                "reportType",
                                "FRAUD",
                                "description",
                                "商品描述与实际严重不符，疑似诈骗，请求平台核实处理。",
                                "evidence",
                                java.util.List.of(evidence)));

        mvc.perform(
                        post("/api/reports")
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                                .header("Authorization", "Bearer " + reporter.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk());

        mvc.perform(
                        post("/api/reports")
                                .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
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
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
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
        String proof = java.util.UUID.randomUUID().toString();
        db.update("INSERT INTO handover_evidence(id,order_id,object_key) VALUES (?,?,?)", proof, id, proof);
        orderService.handover(seller.userId(), id, new com.campus.trade.api.HandoverRequest(
                LocalDateTime.now(), "图书馆", DeliveryMethod.IN_PERSON, java.util.List.of(proof),
                orderService.issueHandoverCode(buyer.userId(), id).code()));
        orderService.complete(buyer.userId(), id);
        orderService.complete(buyer.userId(), id);
        assertTransition(item.getId(), "RESERVED", "SOLD", buyer.userId());
    }

    @Test
    void databaseRejectsASecondActiveOrderEvenWithoutTheService() throws Exception {
        var seller = register("20269704");
        var buyer = register("20269705");
        var item = listedItem(seller.userId());
        createOrder(buyer, item.getId());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> db.update("INSERT INTO order_ticket(id,item_id,status,paid_offline) VALUES (?,?,?,false)",
                        java.util.UUID.randomUUID().toString(), item.getId(), "PENDING_HANDOVER"));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="RUN_MINIO_TEST", matches="true")
    void privateDeliveryImageRoundTrip() throws Exception {
        var seller = register("20269706");
        var buyer = register("20269707");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());
        orderService.sellerConfirm(seller.userId(), orderId);
        String path = "/api/orders/" + orderId + "/evidence";
        var bytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", bytes);
        var image = new org.springframework.mock.web.MockMultipartFile("file", "proof.png", "image/png", bytes.toByteArray());
        String uploaded = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
                        .file(image).header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(uploaded).at("/data/id").asText();
        mvc.perform(get(path).header("Authorization", "Bearer " + buyer.token()))
                .andExpect(jsonPath("$.data.length()").value(0));
        orderService.handover(seller.userId(), orderId, new com.campus.trade.api.HandoverRequest(
                LocalDateTime.now(), "图书馆", DeliveryMethod.IN_PERSON, java.util.List.of(id),
                orderService.issueHandoverCode(buyer.userId(), orderId).code()));
        String links = mvc.perform(get(path).header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(id))
                .andReturn().getResponse().getContentAsString();
        var uri = java.net.URI.create(mapper.readTree(links).at("/data/0/url").asText());
        assertTrue(uri.getQuery().contains("X-Amz-Expires=900"));
        var client = java.net.http.HttpClient.newHttpClient();
        var response = client.send(java.net.http.HttpRequest.newBuilder(uri).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, response.statusCode());
        org.junit.jupiter.api.Assertions.assertArrayEquals(bytes.toByteArray(), response.body());
        assertEquals(1, db.queryForObject("SELECT count(*) FROM handover_evidence_view WHERE order_id=? AND actor_id=?",
                Integer.class, orderId, buyer.userId()));
    }

    @Test
    void deliveryEvidenceIsVisibleOnlyToParticipantsAndStaff() throws Exception {
        var seller = register("20269701");
        var buyer = register("20269702");
        var outsider = register("20269703");
        String orderId = createOrder(buyer, listedItem(seller.userId()).getId());
        String path = "/api/orders/" + orderId + "/evidence";
        mvc.perform(get(path).header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(path).header("Authorization", "Bearer " + outsider.token()))
                .andExpect(status().isForbidden());
        var photo = new org.springframework.mock.web.MockMultipartFile("file", "test.png", "image/png", new byte[]{1});
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
                        .file(photo).header("Authorization", "Bearer " + buyer.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void ordersListRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_FAIL"));
    }
}
