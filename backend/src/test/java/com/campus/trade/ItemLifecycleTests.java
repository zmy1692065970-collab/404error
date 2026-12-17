package com.campus.trade;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
import com.campus.trade.service.ItemMediaStore;
import com.campus.trade.service.ItemService;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

import javax.imageio.ImageIO;

/** 使用真实事务、行锁、认证状态和数据库，只替换外部对象存储端口。 */
@SpringBootTest
@ActiveProfiles("demo")
class ItemLifecycleTests {
    @Autowired ItemService service;
    @Autowired com.campus.trade.notify.NotificationDispatcher dispatcher;
    @Autowired com.campus.trade.notify.NotificationService notifications;
    @Autowired com.campus.trade.service.RestockService restocks;
    @Autowired org.springframework.jdbc.core.JdbcTemplate db;
    @Autowired com.campus.trade.notify.StateChangeScannerJob scanner;
    @Autowired UserRepository users;
    @Autowired ItemRepository items;
    @Autowired ItemImageRepository images;
    @Autowired CategoryRepository categories;
    @MockBean ItemMediaStore media;
    String seller;
    String auditor;
    String category;

    String account(Role role) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return users.save(
                        new UserAccount(suffix, "测试账号", "测试用户", "计算机学院", "unused", role)
                                .markDemoVerified())
                .getId();
    }

    @BeforeEach
    void setup() {
        seller = account(Role.STUDENT);
        auditor = account(Role.AUDITOR);
        String key = UUID.randomUUID().toString();
        category = categories.save(new Category(key, "测试" + key, 9)).getId();
    }

    @Test
    void marketPagesCountOnlyMatchingListedItemsAndKeepStableOrder() {
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 26; i++) {
            Item item = new Item();
            item.setCategoryId(category);
            item.setSellerId(seller);
            item.setTitle("测试教材");
            item.setPrice(BigDecimal.TEN);
            if (i < 25) {
                item.setStatus(ItemStatus.LISTED);
                expected.add(item.getId());
            }
            items.save(item);
        }
        Collections.sort(expected);
        var filters = new com.campus.trade.service.MarketSearch("教材", category, null, null, null, null, "priceAsc");
        for (int page = 1; page <= 3; page++) {
            var result = service.searchPage(filters, page, 10);
            assertEquals(25, result.total());
            assertEquals(expected.subList((page - 1) * 10, Math.min(page * 10, 25)),
                    result.items().stream().map(Item::getId).toList());
        }
        assertTrue(service.searchPage(filters, 4, 10).items().isEmpty());
        assertThrows(BusinessError.class, () -> service.searchPage(filters, 0, 10));
        assertThrows(BusinessError.class, () -> service.searchPage(filters, 1, 101));
    }

    ItemRequest form(String price) {
        return new ItemRequest(
                category,
                "程序设计教材",
                "保存完整",
                new BigDecimal(price),
                ItemCondition.LIKE_NEW,
                DeliveryMethod.IN_PERSON);
    }

    MockMultipartFile photo(int color) throws Exception {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, color);
        var buffer = new ByteArrayOutputStream();
        ImageIO.write(image, "png", buffer);
        return new MockMultipartFile("file", "photo.png", "image/png", buffer.toByteArray());
    }

    long version(String id) {
        return items.findById(id).orElseThrow().getVersion();
    }

    String pending() throws Exception {
        String id = service.create(seller, form("0.10")).getId();
        service.addImage(id, seller, photo(1));
        service.submit(id, seller);
        service.claim(id, auditor, version(id));
        return id;
    }

    @Test
    void listedPriceChangesDeliverUnreadAlertsToSubscribedFavorites() throws Exception {
        String id = pending(), buyer = account(Role.STUDENT), muted = account(Role.STUDENT);
        service.audit(id, auditor, new AuditRequest(true, null, version(id)));
        service.edit(id, seller, form("100"));
        service.favorite(buyer, id);
        service.favorite(muted, id);
        service.setPriceAlerts(muted, id, false);
        service.favorite(muted, id);
        assertEquals(ItemStatus.LISTED, service.edit(id, seller, form("80")).getStatus());
        assertEquals(new BigDecimal("80.00"), service.get(id).getPrice());
        service.edit(id, seller, form("80.00"));
        service.edit(id, seller, form("90"));
        service.edit(id, seller, form("80"));
        service.unfavorite(buyer, id);
        service.edit(id, seller, form("60"));
        String query = "SELECT id FROM event_outbox WHERE aggregate_id=? AND event_type='FAVORITE_PRICE_DROP'";
        var events = db.queryForList(query, String.class, id);
        assertEquals(2, events.size());
        for (String event : events) dispatcher.dispatchOne(event, java.time.LocalDateTime.now().plusSeconds(1));
        var inbox = notifications.list(buyer, 1, 10, true).items();
        assertEquals(Set.of("程序设计教材：¥100.00 → ¥80.00", "程序设计教材：¥90.00 → ¥80.00"),
                inbox.stream().filter(n -> id.equals(n.refId())).map(n -> n.content()).collect(java.util.stream.Collectors.toSet()));
        assertEquals(0, notifications.unreadCount(muted));
    }

    @Test
    void restockSubscriptionsMatchExactCategoryTitleAndBudgetOncePerItem() throws Exception {
        String buyer = account(Role.STUDENT), other = account(Role.STUDENT);
        String id = pending();
        String title = form("0.10").title();
        restocks.subscribe(buyer, category, " " + title + " ", null);
        restocks.subscribe(buyer, category, title, new BigDecimal("0.09"));
        assertEquals(1, restocks.list(buyer).size());
        var subscription = restocks.list(buyer).get(0);
        assertEquals(new BigDecimal("0.09"), subscription.maxPrice());
        assertTrue(restocks.list(other).isEmpty());
        assertThrows(BusinessError.class, () -> restocks.cancel(other, subscription.id()));
        assertThrows(BusinessError.class, () -> restocks.setBudget(other, subscription.id(), null));
        assertThrows(BusinessError.class, () -> restocks.setBudget(buyer, subscription.id(), new BigDecimal("-1")));
        assertThrows(BusinessError.class, () -> restocks.subscribe(buyer, category, title, new BigDecimal("1.001")));
        restocks.subscribe(other, "cat-other", title, null);
        restocks.subscribe(other, category, title + "练习册", null);
        restocks.subscribe(seller, category, title, null);
        service.audit(id, auditor, new AuditRequest(true, null, version(id)));
        String sql = "SELECT recipient_id FROM event_outbox WHERE event_type='RESTOCK_MATCH' AND aggregate_type='ITEM' AND aggregate_id=?";
        assertTrue(db.queryForList(sql, String.class, id).isEmpty());
        restocks.setBudget(buyer, subscription.id(), new BigDecimal("0.10"));
        String next = pending();
        assertTrue(db.queryForList(sql, String.class, next).isEmpty());
        service.audit(next, auditor, new AuditRequest(true, null, version(next)));
        service.offShelf(next, seller);
        service.onShelf(next, seller);
        service.claim(next, auditor, version(next));
        service.audit(next, auditor, new AuditRequest(true, null, version(next)));
        assertEquals(List.of(buyer), db.queryForList(sql, String.class, next));
        restocks.cancel(buyer, subscription.id());
        String afterCancel = pending();
        service.audit(afterCancel, auditor, new AuditRequest(true, null, version(afterCancel)));
        assertTrue(db.queryForList(sql, String.class, afterCancel).isEmpty());
    }

    @Test
    void exactTitleSearchOnlyReturnsListedCopiesInTheSameCategory() {
        String original = service.create(seller, form("15.00")).getId();
        String copy = service.create(seller, form("18.00")).getId();
        String unrelated = service.create(seller, form("20.00")).getId();
        db.update("UPDATE item SET status='SOLD' WHERE id=?", original);
        db.update("UPDATE item SET status='LISTED' WHERE id IN (?,?)", copy, unrelated);
        db.update("UPDATE item SET title='其他教材', description='程序设计教材' WHERE id=?", unrelated);
        var search = new com.campus.trade.service.MarketSearch("程序设计教材", category, null, null, null, null, "newest", true);
        assertEquals(List.of(copy), service.searchPage(search,1,10).items().stream().map(Item::getId).toList());
        db.update("UPDATE item SET status='DELISTED' WHERE id=?", copy);
        assertEquals(0, service.searchPage(search,1,10).total());
    }

    @Test
    void rejectionComparisonKeepsOldPriceAndOriginalPhotosAfterReplacement() throws Exception {
        String id = pending();
        service.audit(id, auditor, new AuditRequest(false, "请更换图片", version(id)));
        service.edit(id, seller, form("5.00"));
        service.submit(id, seller);
        var priceOnly = service.comparison(id, auditor, version(id));
        assertEquals("请更换图片", priceOnly.reason());
        assertEquals(new BigDecimal("0.10"), priceOnly.previous().price());
        assertEquals(new BigDecimal("5.00"), priceOnly.current().price());
        assertEquals(priceOnly.previous().photos(), priceOnly.current().photos());
        service.claim(id, auditor, version(id));
        service.audit(id, auditor, new AuditRequest(false, "原图仍不清楚", version(id)));
        service.removeImage(id, seller, images.findByItemIdOrderByPosition(id).get(0).getId());
        service.addImage(id, seller, photo(0xFF0000));
        service.submit(id, seller);
        var replaced = service.comparison(id, auditor, version(id));
        assertEquals("原图仍不清楚", replaced.reason());
        assertEquals(priceOnly.current().photos(), replaced.previous().photos());
        assertNotEquals(replaced.previous().photos(), replaced.current().photos());
    }

    @Test
    void databaseRequiresReasonOnlyForRejectedAudits() {
        String insert = "INSERT INTO audit_record(id, approved, reject_reason) VALUES (?, ?, ?)";
        for (String reason : Arrays.asList(null, "", " \t\n", "　")) {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> db.update(insert, UUID.randomUUID().toString(), false, reason));
        }
        assertEquals(1, db.update(insert, UUID.randomUUID().toString(), false, "请补清晰图片"));
        assertEquals(1, db.update(insert, UUID.randomUUID().toString(), true, null));
    }

    @Test
    void cannotApproveAnItemIfItsNotificationCannotBePersisted() throws Exception {
        String id = pending();
        // 仅阻止本商品的通过通知，模拟数据库拒写，其他商品和后台任务照常运行。
        db.execute("ALTER TABLE event_outbox ADD CONSTRAINT qa_refuse_approval CHECK "
                + "(aggregate_id <> '" + id + "' OR event_type <> 'ITEM_APPROVED')");
        try {
            assertThrows(RuntimeException.class,
                    () -> service.audit(id, auditor, new AuditRequest(true, null, version(id))));
            assertEquals(ItemStatus.PENDING_REVIEW, items.findById(id).orElseThrow().getStatus());
            assertEquals(0, db.queryForObject("SELECT count(*) FROM state_transition_log "
                    + "WHERE entity_id=? AND next_state='LISTED'", Integer.class, id));
        } finally {
            db.execute("ALTER TABLE event_outbox DROP CONSTRAINT qa_refuse_approval");
        }
        service.audit(id, auditor, new AuditRequest(true, null, version(id)));
        scanner.scanOnce();
        assertEquals(1, db.queryForObject("SELECT count(*) FROM event_outbox "
                + "WHERE aggregate_id=? AND event_type='ITEM_APPROVED'", Integer.class, id));
    }

    @Test
    void onlyOneReviewerCanClaimAndDecideOnTheSameSubmission() throws Exception {
        String id = service.create(seller, form("3.50")).getId();
        service.addImage(id, seller, photo(1));
        long submittedVersion = service.submit(id, seller).getVersion();
        List<String> reviewers = List.of(auditor, account(Role.AUDITOR));
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> outcomes = new ArrayList<>();
            for (String reviewer : reviewers) {
                outcomes.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        service.claim(id, reviewer, submittedVersion);
                        return 200;
                    } catch (BusinessError error) {
                        return error.status;
                    }
                }));
            }
            List<Integer> statuses = List.of(outcomes.get(0).get(10, TimeUnit.SECONDS),
                    outcomes.get(1).get(10, TimeUnit.SECONDS));
            assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
            Item claimed = items.findById(id).orElseThrow();
            String winner = reviewers.get(statuses.indexOf(200));
            String other = reviewers.get(statuses.indexOf(409));
            assertEquals(winner, claimed.getClaimedBy());
            var decision = new AuditRequest(true, null, claimed.getVersion());
            // 即使另一位审核员刷新到了最新版本，也不能代替领取人提交结论。
            assertEquals(409, assertThrows(BusinessError.class,
                    () -> service.audit(id, other, decision)).status);
            assertEquals(ItemStatus.LISTED, service.audit(id, winner, decision).getStatus());
            assertEquals(List.of(winner), db.queryForList(
                    "SELECT auditor_id FROM audit_record WHERE item_id=?", String.class, id));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void stalePageCannotClaimOrDecideOnResubmittedItem() throws Exception {
        String id = pending();
        long oldVersion = version(id);
        service.audit(id, auditor, new AuditRequest(false, "请核实价格", oldVersion));
        service.edit(id, seller, form("3.50"));
        Item submitted = service.submit(id, seller);
        assertEquals(409, assertThrows(BusinessError.class,
                () -> service.claim(id, auditor, oldVersion)).status);
        Item claimed = service.claim(id, auditor, submitted.getVersion());
        for (boolean approve : List.of(true, false)) {
            assertEquals(409, assertThrows(BusinessError.class,
                    () -> service.audit(id, auditor, new AuditRequest(approve, "旧页面", oldVersion))).status);
        }
        assertEquals(1, db.queryForObject("SELECT count(*) FROM audit_record WHERE item_id=?", Integer.class, id));
        assertEquals(ItemStatus.PENDING_REVIEW, items.findById(id).orElseThrow().getStatus());
        assertEquals(ItemStatus.LISTED, service.audit(id, auditor,
                new AuditRequest(true, null, claimed.getVersion())).getStatus());
    }

    @Test
    void reviewRejectionResubmissionAndListing() throws Exception {
        String id = pending();
        assertThrows(
                BusinessError.class,
                () -> service.audit(id, account(Role.AUDITOR), new AuditRequest(true, null, version(id))));
        assertThrows(
                BusinessError.class,
                () -> service.audit(id, auditor, new AuditRequest(false, "  ", version(id))));
        assertEquals(
                ItemStatus.REJECTED,
                service.audit(id, auditor, new AuditRequest(false, "请核实定价", version(id))).getStatus());
        var rejected = service.mine(seller).stream()
                .filter(item -> id.equals(item.getId())).findFirst().orElseThrow();
        assertEquals("请核实定价", rejected.getRejectReason());
        assertThrows(BusinessError.class, () -> service.submit(id, seller));
        service.edit(id, seller, form("3.50"));
        service.edit(id, seller, form("0.1"));
        assertThrows(BusinessError.class, () -> service.submit(id, seller));
        service.edit(id, seller, form("5000.00"));
        assertEquals(ItemStatus.PENDING_REVIEW, service.submit(id, seller).getStatus());
        service.claim(id, auditor, version(id));
        assertEquals(
                ItemStatus.LISTED,
                service.audit(id, auditor, new AuditRequest(true, null, version(id))).getStatus());
        assertEquals(ItemStatus.DELISTED, service.offShelf(id, seller).getStatus());
        assertEquals(ItemStatus.PENDING_REVIEW, service.onShelf(id, seller).getStatus());
        service.claim(id, auditor, version(id));
        service.audit(id, auditor, new AuditRequest(true, null, version(id)));
        assertEquals(ItemStatus.LISTED, service.edit(id, seller, form("9.90")).getStatus());
        service.addImage(id, seller, photo(2));
        scanner.scanOnce();
        assertEquals(4, db.queryForObject("""
                SELECT count(*) FROM event_outbox WHERE aggregate_id=? AND event_type='ITEM_SUBMITTED'
                """, Integer.class, id));
        for (String code : List.of("SMI-01-ST-02", "SMI-01-ST-05", "SMI-01-ST-07", "SMI-01-ST-10")) {
            assertEquals(1, db.queryForObject("SELECT count(*) FROM event_outbox WHERE aggregate_id=? AND transition_code=?",
                    Integer.class, id, code), code);
        }
    }

    @Test
    void validatesDraftAndImageContentsBeforeSubmission() throws Exception {
        String id =
                service.create(seller, new ItemRequest(null, null, null, null, null, null)).getId();
        assertThrows(BusinessError.class, () -> service.submit(id, seller));
        for (String price : List.of("0.09", "1.001", "5000.01"))
            assertThrows(BusinessError.class, () -> service.edit(id, seller, form(price)));
        service.edit(id, seller, form("0.10"));
        assertThrows(BusinessError.class, () -> service.submit(id, seller));
        var fake = new MockMultipartFile("file", "sample.png", "image/png", new byte[] {1, 2, 3});
        assertEquals(
                "UPLOAD_FAIL",
                assertThrows(BusinessError.class, () -> service.addImage(id, seller, fake)).code);
        var large = new MockMultipartFile("file", new byte[5 * 1024 * 1024 + 1]);
        assertThrows(BusinessError.class, () -> service.addImage(id, seller, large));
        doThrow(BusinessError.upload("模拟对象存储失败")).when(media).put(anyString(), anyString(), any());
        assertEquals(
                502,
                assertThrows(BusinessError.class, () -> service.addImage(id, seller, photo(1)))
                        .status);
        assertEquals(ItemStatus.DRAFT, items.findById(id).orElseThrow().getStatus());
        assertTrue(images.findByItemIdOrderByPosition(id).isEmpty());
        reset(media);
        String first = service.addImage(id, seller, photo(1));
        assertEquals(first, service.addImage(id, seller, photo(1)));
        for (int i = 2; i <= 9; i++) service.addImage(id, seller, photo(i));
        assertThrows(BusinessError.class, () -> service.addImage(id, seller, photo(10)));
        assertThrows(BusinessError.class, () -> service.imageLinks(id, null));
        assertThrows(BusinessError.class, () -> service.imageLinks(id, account(Role.STUDENT)));
        service.removeImage(id, seller, first);
        assertEquals(8, service.imageLinks(id, seller).size());
        service.submit(id, seller);
        assertEquals(8, service.imageLinks(id, auditor).size());
        service.claim(id, auditor, version(id));
        service.audit(id, auditor, new AuditRequest(true, null, version(id)));
        assertEquals(8, service.imageLinks(id, null).size());
        service.addImage(id, seller, photo(10));
        assertEquals(ItemStatus.PENDING_REVIEW, items.findById(id).orElseThrow().getStatus());
    }

    @Test
    void detectsJpegAndWebpWithoutTrustingClientMime() throws Exception {
        String id = service.create(seller, form("5.00")).getId();
        var jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "jpeg", jpeg);
        service.addImage(
                id,
                seller,
                new MockMultipartFile(
                        "file", "x.bin", "application/octet-stream", jpeg.toByteArray()));
        byte[] webp =
                Base64.getDecoder()
                        .decode(
                                "UklGRjwAAABXRUJQVlA4IDAAAADQAQCdASoCAAIAAUAmJaACdLoB+AADsAD+8ut//NgVzXPv9//S4P0uD9Lg/9KQAAA=");
        service.addImage(id, seller, new MockMultipartFile("file", "x.png", "image/png", webp));
        assertEquals(
                List.of("image/jpeg", "image/webp"),
                images.findByItemIdOrderByPosition(id).stream()
                        .map(ItemImage::getContentType)
                        .toList());
    }

    @Test
    void rejectsUnverifiedAndNonOwner() {
        var user = users.findById(seller).orElseThrow();
        user.setVerificationStatus(VerificationStatus.UNVERIFIED);
        users.save(user);
        assertThrows(BusinessError.class, () -> service.create(seller, form("1.00")));
        String owner = account(Role.STUDENT);
        String id = service.create(owner, form("1.00")).getId();
        assertThrows(BusinessError.class, () -> service.edit(id, seller, form("2.00")));
        assertEquals(new BigDecimal("1.00"), items.findById(id).orElseThrow().getPrice());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "PG_CONCURRENCY", matches = "(?i)true")
    void fiveConnectionsApproveOnlyOneOfFiveItemsNearTheLimitForTwentyRounds() throws Exception {
        for (int i = 0; i < 19; i++) {
            Item item = service.create(seller, form("2.00"));
            item.setStatus(i == 0 ? ItemStatus.RESERVED : ItemStatus.LISTED);
            items.save(item);
        }
        for (int round = 1; round <= 20; round++) {
            List<PostgresRace.Attempt> attempts = new ArrayList<>();
            List<String> candidates = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                String id = pending();
                candidates.add(id);
                attempts.add(new PostgresRace.Attempt("approve", () -> {
                    service.audit(id, auditor, new AuditRequest(true, null, version(id)));
                    return "listed";
                }));
            }
            var results = PostgresRace.run("listing-cap", round, attempts, db, transactions);
            assertEquals(1, results.stream().filter(r -> "listed".equals(r.outcome())).count());
            assertEquals(4, results.stream().filter(r -> "RULE_VIOLATION".equals(r.outcome())).count());
            var approved = items.findAllById(candidates).stream().filter(i -> i.getStatus() == ItemStatus.LISTED).toList();
            assertEquals(1, approved.size());
            assertEquals(20, items.countBySellerIdAndStatusIn(seller, List.of(ItemStatus.LISTED, ItemStatus.RESERVED)));
            service.offShelf(approved.get(0).getId(), seller);
        }
    }

    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;

    @Test
    void competingApprovalsShareSellerLimitIncludingReservations() throws Exception {
        String left = pending(), right = pending();
        for (int i = 0; i < 19; i++) {
            Item item = service.create(seller, form("2.00"));
            item.setStatus(i == 0 ? ItemStatus.RESERVED : ItemStatus.LISTED);
            items.save(item);
        }
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (String id : List.of(left, right))
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    try {
                                        service.audit(id, auditor, new AuditRequest(true, null, version(id)));
                                        return true;
                                    } catch (BusinessError ex) {
                                        assertEquals("RULE_VIOLATION", ex.code);
                                        return false;
                                    }
                                }));
            start.countDown();
            assertNotEquals(
                    futures.get(0).get(10, TimeUnit.SECONDS),
                    futures.get(1).get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(
                20,
                items.countBySellerIdAndStatusIn(
                        seller, List.of(ItemStatus.LISTED, ItemStatus.RESERVED)));
        String draft = service.create(seller, form("2.00")).getId();
        service.addImage(draft, seller, photo(1));
        assertThrows(BusinessError.class, () -> service.submit(draft, seller));
    }
}
