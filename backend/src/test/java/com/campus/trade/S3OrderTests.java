package com.campus.trade;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

import com.campus.trade.domain.*;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.security.JwtService;
import com.campus.trade.service.OrderService;
import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
class S3OrderTests {
    @Autowired TestRestTemplate http;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired ItemRepository items;
    @Autowired JdbcTemplate db;
    @Autowired OrderService orderService;
    @Autowired com.campus.trade.notify.StateChangeScannerJob scanner;
    @Autowired com.campus.trade.notify.OutboxRelayJob relay;

    private record Actor(String id, String token, String studentId) {}

    private Actor actor(String nickname) {
        String studentId =
                String.valueOf(ThreadLocalRandom.current().nextLong(100000000000L, 1000000000000L));
        UserAccount account =
                new UserAccount(
                        studentId, nickname, "S3 private name", "Science", "unused", Role.STUDENT);
        account.setPhone("13912345678");
        account.setEmail("s3-private@example.edu");
        users.save(account.markDemoVerified());
        return new Actor(account.getId(), jwt.token(account), studentId);
    }

    private String listed(Actor seller) {
        Item item = new Item();
        item.setSellerId(seller.id());
        item.setTitle("S3 textbook");
        item.setDescription("S3 order fixture");
        item.setCategoryId("cat-textbook");
        item.setPrice(new BigDecimal("15.00"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item).getId();
    }

    private Map<String, String> orderBody(String item) {
        return Map.of(
                "itemId",
                item,
                "agreedDeliveryTime",
                LocalDateTime.now().plusDays(2).withNano(0).toString(),
                "agreedDeliveryPlace",
                "Library");
    }

    private ResponseEntity<JsonNode> request(
            Actor actor, HttpMethod method, String path, String key, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(actor.token());
        if (key != null) headers.set("Idempotency-Key", key);
        if (body != null) headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(
                "/api/orders" + path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private JsonNode success(ResponseEntity<JsonNode> result) {
        assertTrue(result.getStatusCode().is2xxSuccessful(), result::toString);
        assertNotNull(result.getBody());
        return result.getBody().required("data");
    }

    private String key() {
        return UUID.randomUUID().toString();
    }

    private int count(String sql, Object... params) {
        return db.queryForObject(sql, Integer.class, params);
    }

    private <T> List<T> race(List<Callable<T>> calls) throws Exception {
        CyclicBarrier start = new CyclicBarrier(calls.size());
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            var futures =
                    calls.stream()
                            .map(
                                    call ->
                                            pool.submit(
                                                    () -> {
                                                        start.await(10, TimeUnit.SECONDS);
                                                        return call.call();
                                                    }))
                            .toList();
            List<T> responses = new ArrayList<>();
            for (var future : futures) responses.add(future.get(20, TimeUnit.SECONDS));
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    private String acceptedOrder(Actor seller, Actor buyer, String item) {
        String id = success(request(buyer, POST, "", key(), orderBody(item))).required("id").asText();
        success(request(seller, PUT, "/" + id + "/accept", null, null));
        return id;
    }

    private void delivered(String id) {
        db.update("INSERT INTO handover_record(id,order_id,seller_recorded,buyer_confirmed) VALUES (?,?,true,false)", key(), id);
    }

    @Test
    void negotiatedTerminationNeedsBothPartiesAndReleasesOnlyAfterConsent() {
        Actor seller = actor("Seller"), buyer = actor("Buyer"), other = actor("Other");
        String item = listed(seller), id = acceptedOrder(seller,buyer,item), path = "/" + id;
        var reason = Map.of("reason", "行程改变");
        assertEquals(409, request(buyer,POST,path+"/returns",null,reason).getStatusCode().value());
        success(request(buyer, POST, path+"/termination",null,reason));
        assertEquals(ItemStatus.RESERVED, items.findById(item).orElseThrow().getStatus());
        for (Actor actor : List.of(buyer, other))
            assertEquals(403,request(actor, POST,path+"/termination/agree",null,null).getStatusCode().value());
        success(request(seller,POST,path+"/termination/agree",null,null));
        assertEquals(ItemStatus.LISTED,items.findById(item).orElseThrow().getStatus());
    }

    @Test
    void pendingTerminationPausesDeliveryAndOnlyRequesterCanResumeIt() {
        Actor seller = actor("Seller"), buyer = actor("Buyer"), other = actor("Other");
        String item = listed(seller), id = acceptedOrder(seller, buyer, item), path = "/" + id;
        String photo = key();
        db.update("INSERT INTO handover_evidence(id,order_id,object_key) VALUES (?,?,?)", photo, id, key());
        var delivery = Map.of("actualDeliveryTime", LocalDateTime.now().toString(),
                "deliveryPlace", "Library", "evidenceIds", List.of(photo));
        success(request(buyer, POST, path + "/termination", null, Map.of("reason", "行程改变")));
        assertEquals(409, request(seller, POST, path + "/deliveries", null, delivery).getStatusCode().value());
        assertEquals(0, count("SELECT COUNT(*) FROM handover_record WHERE order_id=?", id));
        var sellerActions = success(request(seller, GET, "", null, null)).get(0).required("allowedActions");
        assertFalse(sellerActions.toString().contains("HANDOVER"));
        assertTrue(sellerActions.toString().contains("AGREE_TERMINATION"));
        var buyerActions = success(request(buyer, GET, "", null, null)).get(0).required("allowedActions");
        assertTrue(buyerActions.toString().contains("WITHDRAW_TERMINATION"));
        for (Actor actor : List.of(seller, other))
            assertEquals(403, request(actor, POST, path + "/termination/withdraw", null, null).getStatusCode().value());
        success(request(buyer, POST, path + "/termination/withdraw", null, null));
        assertEquals(409, request(seller, POST, path + "/termination/agree", null, null).getStatusCode().value());
        success(request(seller, POST, path + "/deliveries", null, delivery));
    }

    @Test
    void pendingTerminationBlocksOfflinePaymentUntilWithdrawal() {
        Actor seller = actor("Seller"), buyer = actor("Buyer");
        String id = acceptedOrder(seller, buyer, listed(seller)), path = "/" + id;
        success(request(buyer, POST, path + "/termination", null, Map.of("reason", "暂缓交易")));
        assertEquals(409, request(seller, POST, path + "/paid", null, null).getStatusCode().value());
        JsonNode view = success(request(seller, GET, "", null, null)).get(0);
        assertFalse(view.required("paidOffline").asBoolean());
        assertFalse(view.required("allowedActions").toString().contains("MARK_PAID"));
        assertEquals(0, count("SELECT COUNT(*) FROM state_transition_log WHERE entity_type='OFFLINE_PAYMENT' AND entity_id=?", id));

        success(request(buyer, POST, path + "/termination/withdraw", null, null));
        assertTrue(success(request(seller, GET, "", null, null)).get(0).required("allowedActions").toString().contains("MARK_PAID"));
        for (int attempt = 0; attempt < 2; attempt++)
            assertTrue(success(request(seller, POST, path + "/paid", null, null)).required("paidOffline").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM state_transition_log WHERE entity_type='OFFLINE_PAYMENT' AND entity_id=?", id));
    }

    @Test
    void onlyOrderPartiesCanOpenTheNegotiationConversation() {
        Actor seller = actor("Seller"), buyer = actor("Buyer"), other = actor("Other");
        String path = "/" + acceptedOrder(seller, buyer, listed(seller));
        String chat = path + "/termination/chat";
        success(request(buyer, POST, path + "/termination", null, Map.of("reason", "时间冲突")));
        JsonNode thread = success(request(seller, POST, chat, null, null));
        assertEquals(thread.required("id"), success(request(buyer, POST, chat, null, null)).required("id"));
        assertEquals(403, request(other, POST, chat, null, null).getStatusCode().value());
        success(request(seller, POST, path + "/termination/agree", null, null));
        assertEquals(409, request(buyer, POST, chat, null, null).getStatusCode().value());
    }

    @Test
    void returnRejectionOpensDisputeAndOnlyAdministratorCanFinishTrade() {
        Actor seller = actor("Seller"), buyer = actor("Buyer"), other = actor("Other");
        String item = listed(seller), id = acceptedOrder(seller,buyer,item), path = "/" + id;
        delivered(id);
        var reason = Map.of("reason","实物与描述不符");
        success(request(buyer,POST,path+"/returns",null,reason));
        assertEquals(409, request(buyer,POST,path+"/complete",key(),null).getStatusCode().value());
        success(request(seller,POST,path+"/returns/refuse",null,Map.of("reason","交付时核验正常")));
        assertEquals(403,request(other,GET,path+"/returns",null,null).getStatusCode().value());
        assertEquals(ItemStatus.RESERVED,items.findById(item).orElseThrow().getStatus());
        var headers = new HttpHeaders();
        headers.setBearerAuth(other.token());
        var decision = Map.of("decision","UPHOLD","reason","复核交付记录");
        String adminPath = "/api/admin/disputes/" + id + "/decision";
        assertEquals(403,http.exchange(adminPath,POST,new HttpEntity<>(decision,headers),JsonNode.class).getStatusCode().value());
        UserAccount admin = users.findById(other.id()).orElseThrow();
        admin.setRole(Role.ADMIN);
        users.save(admin);
        headers.setBearerAuth(jwt.token(admin));
        success(http.exchange(adminPath,POST,new HttpEntity<>(decision,headers),JsonNode.class));
        assertEquals(409,http.exchange(adminPath,POST,new HttpEntity<>(decision,headers),JsonNode.class).getStatusCode().value());
        assertEquals(ItemStatus.SOLD,items.findById(item).orElseThrow().getStatus());
        assertEquals(1,count("SELECT COUNT(*) FROM handover_record WHERE order_id=? AND buyer_confirmed=false",id));
        assertEquals("UPHOLD",success(request(buyer,GET,path+"/returns",null,null)).get(0).required("decision").asText());
    }

    @Test
    void confirmedPhysicalReturnIsNeededBeforeRelisting() {
        Actor seller = actor("Seller"), buyer = actor("Buyer");
        String item = listed(seller), id = acceptedOrder(seller,buyer,item), path = "/"+id;
        delivered(id);
        var reason = Map.of("reason","退货");
        success(request(buyer,POST,path+"/returns",null,reason));
        success(request(seller,POST,path+"/returns/accept",null,reason));
        assertEquals(ItemStatus.FROZEN,items.findById(item).orElseThrow().getStatus());
        assertEquals(403,request(buyer,POST,path+"/returns/receive",null,null).getStatusCode().value());
        success(request(seller,POST,path+"/returns/receive",null,null));
        assertEquals(ItemStatus.LISTED,items.findById(item).orElseThrow().getStatus());
    }

    @Test
    void afterSalesTransitionsEmitOneNotificationPerPartyWithTransitionCodes() {
        Actor seller = actor("Seller"), buyer = actor("Buyer");
        String item = listed(seller), id = acceptedOrder(seller, buyer, item), path = "/" + id;
        delivered(id);

        success(request(buyer, POST, path + "/returns", null, Map.of("reason", "封面破损")));
        assertEquals(1, notices("RETURN_REQUESTED", "SMO-01-ST-21", seller.id()));
        assertEquals(0, notices("RETURN_REQUESTED", "SMO-01-ST-21", buyer.id()));

        success(request(seller, POST, path + "/returns/accept", null, Map.of("reason", "同意退货")));
        assertEquals(1, notices("ORDER_CANCELLED", "SMO-01-ST-22", buyer.id()));
        assertEquals(1, notices("ORDER_CANCELLED", "SMO-01-ST-22", seller.id()));

        success(request(seller, POST, path + "/returns/receive", null, null));
        assertEquals(1, notices("PHYSICAL_RETURN_RECEIVED", null, buyer.id()));
        // 确认实物退回是卖家自己的动作，不再给自己发通知
        assertEquals(0, notices("PHYSICAL_RETURN_RECEIVED", null, seller.id()));

        // 拒绝退货 → 纠纷，双方各一条，且只有一条（去重键保证重复扫描不重投）
        String disputed = listed(seller), disputedPath = "/" + acceptedOrder(seller, buyer, disputed);
        delivered(disputedPath.substring(1));
        success(request(buyer, POST, disputedPath + "/returns", null, Map.of("reason", "有划痕")));
        success(request(seller, POST, disputedPath + "/returns/refuse", null, Map.of("reason", "交付时完好")));
        assertEquals(1, notices("DISPUTE_OPENED", "SMO-01-ST-23", buyer.id()));
        assertEquals(1, notices("DISPUTE_OPENED", "SMO-01-ST-23", seller.id()));

        // 中继投递后，通知收件箱可见（异步链路的终点）
        relay.runRelayNow();
        assertTrue(count(
                "SELECT COUNT(*) FROM notification WHERE template_code='PHYSICAL_RETURN_RECEIVED' AND recipient_id=?",
                buyer.id()) >= 1);
        assertTrue(count(
                "SELECT COUNT(*) FROM notification WHERE template_code='DISPUTE_OPENED' AND recipient_id=?",
                seller.id()) >= 1);
    }

    private int notices(String eventType, String transitionCode, String recipient) {
        if (transitionCode == null) {
            return count("SELECT COUNT(*) FROM event_outbox WHERE event_type=? AND recipient_id=?", eventType, recipient);
        }
        return count("SELECT COUNT(*) FROM event_outbox WHERE event_type=? AND transition_code=? AND recipient_id=?", eventType, transitionCode, recipient);
    }

    @Test
    void revokingDisputePreservesFreezeAfterPhysicalReturnWithActiveSanction() {
        Actor seller = actor("Seller"), buyer = actor("Buyer"), staff = actor("Staff");
        String item = listed(seller), id = acceptedOrder(seller,buyer,item), path = "/"+id;
        delivered(id);
        var reason = Map.of("reason", "商品不符");
        success(request(buyer,POST,path+"/returns",null,reason));
        success(request(seller,POST,path+"/returns/refuse",null,reason));
        String report = key();
        db.update("INSERT INTO report_ticket(id,description) VALUES (?,?)",report,"复核中");
        db.update("""
                INSERT INTO sanction(id,report_id,target_user_id,target_item_id,level,type,basis_items,
                    executor_id,executed_at,starts_at,status) VALUES (?,?,?,?,1,'ITEM_DELIST','违规',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,'ACTIVE')
                """,key(),report,seller.id(),item,staff.id());
        db.update("UPDATE item SET status='FROZEN' WHERE id=?",item);
        UserAccount admin = users.findById(staff.id()).orElseThrow();
        admin.setRole(Role.ADMIN);
        users.save(admin);
        var headers = new HttpHeaders();
        headers.setBearerAuth(jwt.token(admin));
        success(http.exchange("/api/admin/disputes/"+id+"/decision",POST,
                new HttpEntity<>(Map.of("decision","REVOKE","reason","复核证据后撤销"),headers),JsonNode.class));
        success(request(seller,POST,path+"/returns/receive",null,null));
        assertEquals(ItemStatus.FROZEN,items.findById(item).orElseThrow().getStatus());
        assertEquals("REVOKE",success(request(buyer,GET,path+"/returns",null,null)).get(0).required("decision").asText());
    }

    @Test
    void returnRacingWithCompletionHasOneOutcome() throws Exception {
        Actor seller = actor("Seller"), buyer = actor("Buyer");
        String item = listed(seller), id = acceptedOrder(seller,buyer,item), path = "/" + id;
        delivered(id);
        List<Integer> results = race(List.of(
                () -> request(buyer, POST,path+"/returns",null,Map.of("reason","退货")).getStatusCode().value(),
                () -> request(buyer, POST,path+"/complete",key(),null).getStatusCode().value()));
        assertTrue(results.containsAll(List.of(200,409)));
        assertEquals(results.get(0) == 200 ? 1 : 0, count("SELECT COUNT(*) FROM return_request WHERE order_id=?",id));
        assertEquals(results.get(0) == 200 ? ItemStatus.RESERVED : ItemStatus.SOLD, items.findById(item).orElseThrow().getStatus());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PG_CONCURRENCY", matches = "(?i)true")
    void postgresFiveConnectionsRaceAcceptanceAndExpiryForTwentyRounds() throws Exception {
        Actor seller = actor("RaceSeller"), buyer = actor("RaceBuyer");
        for (int round = 1; round <= 20; round++) {
            String item = listed(seller);
            String id = success(request(buyer, POST, "", key(), orderBody(item))).required("id").asText();
            db.update("UPDATE order_ticket SET created_at=? WHERE id=?", LocalDateTime.now().minusHours(25), id);
            List<PostgresRace.Attempt> attempts = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                if (i % 2 == 0) attempts.add(new PostgresRace.Attempt("accept", () -> {
                    orderService.sellerConfirm(seller.id(), id);
                    return "accepted";
                }));
                else attempts.add(new PostgresRace.Attempt("expire", () ->
                        orderService.cancelIfExpired(id, LocalDateTime.now()) ? "expired" : "skipped"));
            }
            var results = PostgresRace.run("expiry-accept", round, attempts, db, transactions);
            long accepted = results.stream().filter(r -> "accepted".equals(r.outcome())).count();
            long expired = results.stream().filter(r -> "expired".equals(r.outcome())).count();
            assertEquals(1, accepted + expired, "round " + round);
            assertTrue(results.stream().allMatch(r -> java.util.Set.of("accepted", "expired", "skipped", "STATE_CONFLICT").contains(r.outcome())));
            assertEquals(accepted == 1 ? "PENDING_HANDOVER" : "CANCELLED", db.queryForObject(
                    "SELECT status FROM order_ticket WHERE id=?", String.class, id));
            assertEquals(accepted == 1 ? ItemStatus.RESERVED : ItemStatus.LISTED, items.findById(item).orElseThrow().getStatus());
            assertEquals(1, count("SELECT COUNT(*) FROM state_transition_log WHERE entity_type='ORDER' AND entity_id=? AND previous_state='PENDING_SELLER_CONFIRM'", id));
        }
    }

    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;

    @Test
    void racingExpiryAndSellerAcceptanceAgreeOnOrderAndStock() throws Exception {
        Actor seller = actor("Seller");
        Actor buyer = actor("Buyer");
        String item = listed(seller);
        String id =
                success(request(buyer, POST, "", key(), orderBody(item))).required("id").asText();
        db.update(
                "UPDATE order_ticket SET created_at=? WHERE id=?",
                LocalDateTime.now().minusHours(25),
                id);
        List<Integer> results =
                race(
                        List.of(
                                () ->
                                        request(seller, PUT, "/" + id + "/accept", key(), null)
                                                .getStatusCode()
                                                .value(),
                                () -> orderService.cancelExpired()));
        int acceptStatus = results.get(0);
        assertTrue(acceptStatus == 200 || acceptStatus == 409);
        boolean accepted = acceptStatus == 200;
        assertEquals(
                accepted ? "PENDING_HANDOVER" : "CANCELLED",
                db.queryForObject("SELECT status FROM order_ticket WHERE id=?", String.class, id));
        assertEquals(
                accepted ? ItemStatus.RESERVED : ItemStatus.LISTED,
                items.findById(item).orElseThrow().getStatus());
        assertEquals(
                accepted ? 0 : 1,
                count(
                        "SELECT COUNT(*) FROM state_transition_log WHERE entity_id=? AND"
                                + " next_state='LISTED' AND actor_id='SYSTEM'",
                        item));
    }

    @Test
    void rejectionAndExpiryReleaseTheSameReservationOnlyOnce() throws Exception {
        Actor seller = actor("Seller"), buyer = actor("Buyer");
        String item = listed(seller);
        String id = success(request(buyer, POST, "", key(), orderBody(item))).required("id").asText();
        db.update("UPDATE order_ticket SET created_at=? WHERE id=?", LocalDateTime.now().minusHours(25), id);
        List<Integer> outcomes = race(List.of(
                () -> request(seller, PUT, "/" + id + "/reject", key(), Map.of("reason", "卖家无法交付"))
                        .getStatusCode().value(),
                () -> orderService.cancelIfExpired(id, LocalDateTime.now()) ? 200 : 409));
        assertEquals(List.of(200, 409), outcomes.stream().sorted().toList());
        assertEquals(ItemStatus.LISTED, items.findById(item).orElseThrow().getStatus());
        assertEquals(1, count("SELECT count(*) FROM state_transition_log WHERE entity_id=? AND next_state='CANCELLED'", id));
        assertEquals(1, count("SELECT count(*) FROM state_transition_log WHERE entity_id=? AND next_state='LISTED' AND previous_state='RESERVED'", item));
    }

    @Test
    void cancellationRollsBackWhenReservedStockHasChanged() {
        Actor seller = actor("Seller");
        Actor buyer = actor("Buyer");
        String item = listed(seller);
        String id =
                success(request(buyer, POST, "", key(), orderBody(item))).required("id").asText();
        db.update("UPDATE item SET status='SOLD' WHERE id=?", item);
        assertEquals(
                409,
                request(buyer, PUT, "/" + id + "/cancel", key(), null).getStatusCode().value());
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM order_ticket WHERE id=? AND"
                                + " status='PENDING_SELLER_CONFIRM' AND cancelled_at IS NULL",
                        id));
        assertEquals(ItemStatus.SOLD, items.findById(item).orElseThrow().getStatus());
        assertEquals(
                0,
                count(
                        "SELECT COUNT(*) FROM state_transition_log WHERE entity_id=? AND"
                                + " next_state='CANCELLED'",
                        id));
    }

    @Test
    void competingBuyersReserveOnceAndRejectionAllowsAnotherOrder() throws Exception {
        Actor seller = actor("Seller");
        Actor first = actor("First");
        Actor second = actor("Second");
        String item = listed(seller);
        var body = orderBody(item);
        List<ResponseEntity<JsonNode>> results =
                race(
                        List.of(
                                () -> request(first, POST, "", key(), body),
                                () -> request(second, POST, "", key(), body)));
        assertEquals(
                List.of(201, 409),
                results.stream().map(r -> r.getStatusCode().value()).sorted().toList());
        int winner = results.get(0).getStatusCode().value() == 201 ? 0 : 1;
        Actor nextBuyer = winner == 0 ? second : first;
        String order = success(results.get(winner)).required("id").asText();
        assertEquals(1, count("SELECT COUNT(*) FROM order_ticket WHERE item_id=?", item));
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM state_transition_log WHERE entity_id=? AND"
                                + " next_state='RESERVED'",
                        item));
        assertEquals(ItemStatus.RESERVED, items.findById(item).orElseThrow().getStatus());
        var rejected =
                success(
                        request(
                                seller,
                                PUT,
                                "/" + order + "/reject",
                                key(),
                                Map.of("reason", "Schedule changed")));
        assertEquals("CANCELLED", rejected.required("status").asText());
        assertEquals("Schedule changed", rejected.required("cancelReason").asText());
        assertEquals(ItemStatus.LISTED, items.findById(item).orElseThrow().getStatus());
        scanner.scanOnce();
        assertEquals(1, count("SELECT count(*) FROM event_outbox WHERE aggregate_id=? AND event_type='ORDER_CANCELLED'", order));
        assertEquals(1, count("SELECT count(*) FROM event_outbox WHERE aggregate_id=? AND recipient_id=? AND transition_code='SMO-01-ST-17'",
                order, winner == 0 ? first.id() : second.id()));
        String replacement =
                success(request(nextBuyer, POST, "", key(), body)).required("id").asText();
        assertNotEquals(order, replacement);
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM order_ticket WHERE item_id=? AND"
                                + " status='PENDING_SELLER_CONFIRM'",
                        item));
        success(request(seller, PUT, "/" + replacement + "/accept", key(), null));
        assertEquals(1, count("SELECT count(*) FROM event_outbox WHERE aggregate_id=? AND recipient_id=? AND transition_code='SMO-01-ST-15'",
                replacement, nextBuyer.id()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "S3_STRESS", matches = "(?i)true")
    void fiveConcurrentBuyersLeaveOneReservationInEachOfTwentyRounds() throws Exception {
        Actor seller = actor("StressSeller");
        List<Actor> buyers = new ArrayList<>();
        for (int i = 0; i < 5; i++) buyers.add(actor("StressBuyer" + i));
        for (int round = 1; round <= 20; round++) {
            String item = listed(seller);
            var body = orderBody(item);
            List<Callable<ResponseEntity<JsonNode>>> calls = new ArrayList<>();
            for (Actor buyer : buyers) calls.add(() -> request(buyer, POST, "", key(), body));
            var statuses =
                    race(calls).stream().map(r -> r.getStatusCode().value()).sorted().toList();
            assertEquals(List.of(201, 409, 409, 409, 409), statuses, "round " + round);
            assertEquals(1, count("SELECT COUNT(*) FROM order_ticket WHERE item_id=?", item));
            assertEquals(
                    1,
                    count(
                            "SELECT COUNT(*) FROM state_transition_log WHERE entity_id=? AND"
                                    + " next_state='RESERVED'",
                            item));
            assertEquals(ItemStatus.RESERVED, items.findById(item).orElseThrow().getStatus());
        }
    }

    @Test
    void createReplayIsStableAcrossConcurrentRequestsAndRejectsDifferentPayload() throws Exception {
        Actor seller = actor("Seller");
        Actor buyer = actor("Buyer");
        Actor peer = actor("Peer");
        String item = listed(seller);
        String otherItem = listed(seller);
        var body = orderBody(item);
        var otherBody = orderBody(otherItem);
        String shared = key();
        List<ResponseEntity<JsonNode>> results =
                race(
                        List.of(
                                () -> request(buyer, POST, "", shared, body),
                                () -> request(buyer, POST, "", shared, body)));
        assertEquals(results.get(0).getStatusCode(), results.get(1).getStatusCode());
        assertEquals(201, results.get(0).getStatusCode().value());
        assertEquals(success(results.get(0)), success(results.get(1)));
        String id = success(results.get(0)).required("id").asText();
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM order_request WHERE actor_id=? AND request_key=?",
                        buyer.id(),
                        shared));
        success(request(seller, PUT, "/" + id + "/accept", key(), null));
        var replay = request(buyer, POST, "", shared, body);
        assertEquals(results.get(0).getStatusCode(), replay.getStatusCode());
        assertEquals(results.get(0).getBody(), replay.getBody());
        var changedRemark = new java.util.HashMap<>(body);
        changedRemark.put("remark", "请周五交付");
        assertEquals(409, request(buyer, POST, "", shared, changedRemark).getStatusCode().value());
        assertEquals(409, request(buyer, POST, "", shared, otherBody).getStatusCode().value());
        assertEquals(ItemStatus.LISTED, items.findById(otherItem).orElseThrow().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM order_ticket WHERE item_id=?", item));
        assertNotEquals(
                id, success(request(peer, POST, "", shared, otherBody)).required("id").asText());
        db.update(
                "UPDATE order_request SET expires_at=? WHERE actor_id=? AND request_key=?",
                LocalDateTime.now().minusMinutes(1),
                buyer.id(),
                shared);
        var newBody = orderBody(listed(seller));
        var fresh = request(buyer, POST, "", shared, newBody);
        assertEquals(201, fresh.getStatusCode().value());
        assertNotEquals(id, success(fresh).required("id").asText());
        assertEquals(fresh.getBody(), request(buyer, POST, "", shared, newBody).getBody());
    }

    @Test
    void buyerReadsSellersRevisedMeetingAfterConfirmingThroughThePageEndpoint() {
        Actor seller = actor("Seller");
        Actor buyer = actor("Buyer");
        String itemId = listed(seller);
        String orderId = success(request(buyer, POST, "", key(), orderBody(itemId))).required("id").asText();
        LocalDateTime time = LocalDateTime.now().plusDays(4).withNano(0);
        var meeting = Map.of("agreedDeliveryPlace", "教学楼南门", "agreedDeliveryTime", time.toString());

        success(request(seller, POST, "/" + orderId + "/seller-confirm", null, meeting));

        // 买家刷新订单页会重新读取列表，必须能看到卖家确认后的时间和地点。
        JsonNode list = success(request(buyer, GET, "", null, null));
        assertEquals(1, list.size());
        JsonNode saved = list.get(0);
        assertEquals(orderId, saved.required("id").asText());
        assertEquals("PENDING_HANDOVER", saved.required("status").asText());
        assertEquals("教学楼南门", saved.required("agreedDeliveryPlace").asText());
        assertEquals(time, LocalDateTime.parse(saved.required("agreedDeliveryTime").asText()));
    }

    @Test
    void handoverAndParallelCompletionPersistOnceAndReviewsBelongToParticipants() throws Exception {
        Actor seller = actor("Seller");
        Actor buyer = actor("Buyer");
        Actor outsider = actor("Outsider");
        String item = listed(seller);
        String shared = key();
        String id =
                success(request(buyer, POST, "", shared, orderBody(item))).required("id").asText();
        String path = "/" + id;
        assertEquals(
                403, request(outsider, PUT, path + "/accept", key(), null).getStatusCode().value());
        assertEquals(0, success(request(outsider, GET, "", null, null)).size());
        var meeting =
                Map.of(
                        "agreedDeliveryPlace",
                        "North entrance",
                        "agreedDeliveryTime",
                        LocalDateTime.now().plusDays(3).withNano(0).toString());
        var accepted = success(request(seller, PUT, path + "/accept", key(), meeting));
        assertEquals("North entrance", accepted.required("agreedDeliveryPlace").asText());
        assertEquals(
                LocalDateTime.parse(meeting.get("agreedDeliveryTime")),
                LocalDateTime.parse(accepted.required("agreedDeliveryTime").asText()));
        assertTrue(
                success(request(seller, POST, path + "/paid", key(), null))
                        .required("paidOffline")
                        .asBoolean());
        assertTrue(
                request(buyer, POST, path + "/confirm", key(), null)
                        .getStatusCode()
                        .is4xxClientError());
        String evidenceId = key();
        db.update(
                "INSERT INTO handover_evidence(id,order_id,object_key) VALUES (?,?,?)",
                evidenceId,
                id,
                key());
        var handover =
                Map.of(
                        "actualDeliveryTime",
                        LocalDateTime.now().minusMinutes(1).withNano(0).toString(),
                        "deliveryPlace",
                        "Library",
                        "evidenceIds",
                        List.of(evidenceId),
                        "deliveryMethod",
                        "IN_PERSON");
        success(request(seller, POST, path + "/deliveries", key(), handover));
        assertEquals(
                403,
                request(outsider, GET, path + "/evidence", null, null).getStatusCode().value());
        assertEquals(
                403, request(seller, POST, path + "/confirm", key(), null).getStatusCode().value());
        db.update("UPDATE item SET status='LISTED' WHERE id=?", item);
        assertEquals(
                409, request(buyer, POST, path + "/confirm", key(), null).getStatusCode().value());
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM order_ticket WHERE id=? AND status='PENDING_HANDOVER'"
                                + " AND completed_at IS NULL",
                        id));
        assertEquals(
                0,
                count(
                        "SELECT COUNT(*) FROM handover_record WHERE order_id=? AND"
                                + " buyer_confirmed=TRUE",
                        id));
        db.update("UPDATE item SET status='RESERVED' WHERE id=?", item);
        String secondKey = key();
        List<ResponseEntity<JsonNode>> results =
                race(
                        List.of(
                                () -> request(buyer, POST, path + "/confirm", shared, null),
                                () -> request(buyer, POST, path + "/confirm", secondKey, null)));
        for (var result : results)
            assertEquals("COMPLETED", success(result).required("status").asText());
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM state_transition_log WHERE entity_id=? AND"
                                + " next_state='COMPLETED'",
                        id));
        assertEquals(
                2,
                count(
                        "SELECT COUNT(*) FROM order_request WHERE actor_id=? AND request_key=?",
                        buyer.id(),
                        shared));
        var confirmReplay = request(buyer, POST, path + "/confirm", shared, null);
        assertEquals(results.get(0).getStatusCode(), confirmReplay.getStatusCode());
        assertEquals(results.get(0).getBody(), confirmReplay.getBody());
        assertEquals(
                409,
                request(buyer, POST, path + "/confirm", shared, Map.of("changed", true))
                        .getStatusCode()
                        .value());
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM handover_record WHERE order_id=? AND"
                                + " buyer_confirmed=TRUE",
                        id));
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM state_transition_log WHERE entity_id=? AND"
                                + " next_state='SOLD'",
                        item));
        assertEquals(ItemStatus.SOLD, items.findById(item).orElseThrow().getStatus());
        var review = Map.of("rating", 5, "content", "Met on time", "anonymous", true);
        assertEquals(
                403,
                request(outsider, POST, path + "/reviews", key(), review).getStatusCode().value());
        assertEquals(
                400,
                request(
                                buyer,
                                POST,
                                path + "/reviews",
                                key(),
                                Map.of("rating", 5, "content", "x".repeat(501)))
                        .getStatusCode()
                        .value());
        success(request(buyer, POST, path + "/reviews", key(), review));
        assertEquals(
                409,
                request(buyer, POST, path + "/reviews", key(), review).getStatusCode().value());
        // Advance this order beyond the review window without changing the machine clock.
        var completedAt =
                db.queryForObject(
                        "SELECT completed_at FROM order_ticket WHERE id=?",
                        LocalDateTime.class,
                        id);
        db.update(
                "UPDATE order_ticket SET completed_at=? WHERE id=?",
                LocalDateTime.now().minusDays(8),
                id);
        assertTrue(
                request(seller, POST, path + "/reviews", key(), review)
                        .getStatusCode()
                        .is4xxClientError());
        assertEquals(1, count("SELECT COUNT(*) FROM review WHERE order_id=?", id));
        db.update("UPDATE order_ticket SET completed_at=? WHERE id=?", completedAt, id);
        success(request(seller, POST, path + "/reviews", key(), review));
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM review WHERE order_id=? AND reviewer_id=? AND"
                                + " reviewee_id=?",
                        id,
                        buyer.id(),
                        seller.id()));
        assertEquals(
                1,
                count(
                        "SELECT COUNT(*) FROM review WHERE order_id=? AND reviewer_id=? AND"
                                + " reviewee_id=?",
                        id,
                        seller.id(),
                        buyer.id()));
        for (Actor participant : List.of(seller, buyer)) {
            String publicItem = listed(participant);
            JsonNode credit =
                    success(http.getForEntity("/api/items/" + publicItem, JsonNode.class));
            assertEquals(1, credit.required("sellerCompletedTrades").intValue());
            assertEquals(1, credit.required("sellerReviewCount").intValue());
            assertEquals(5.0, credit.required("sellerAverageRating").doubleValue());
            assertEquals("[0,0,0,0,1]", credit.required("sellerRatingDistribution").toString());
        }
        JsonNode view = success(request(buyer, GET, "", null, null)).required(0);
        assertTrue(view.required("alreadyReviewed").asBoolean());
        assertTrue(view.required("handover").required("buyerConfirmed").asBoolean());
        for (String privateValue :
                List.of(
                        seller.studentId(),
                        "13912345678",
                        "s3-private@example.edu",
                        "S3 private name")) {
            assertFalse(view.toString().contains(privateValue));
        }
    }
}
