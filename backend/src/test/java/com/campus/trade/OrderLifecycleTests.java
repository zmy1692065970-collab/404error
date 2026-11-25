package com.campus.trade;

import com.campus.trade.domain.*;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import com.campus.trade.service.ItemService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 甲（O1 下单锁定 + I1 发布/提交审核）的代码质量实践测试。
 *
 * <p>命名约定：{@code o1_/i1_/passes_} 前缀表示“检验需求约束已满足”的用例；
 * {@code bug_} 前缀表示“复现当前实现缺陷”的用例，修复后应转为通过，并作为回归基线保留。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class OrderLifecycleTests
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
    ItemService itemService;

    private record Session(String token, String userId) {}

    /** 注册并登录一个学生，返回 token 与用户 id */
    private Session register(String studentId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of(
                "studentId", studentId,
                "nickname", "甲" + studentId.substring(studentId.length() - 4),
                "realName", "测试用户",
                "college", "计算机学院",
                "password", "password123"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode data = mapper.readTree(response).path("data");
        return new Session(data.path("token").asText(), data.path("user").path("id").asText());
    }

    /** 造一个指定状态的商品（直连仓库，跳过 UI 流程） */
    private Item item(String sellerId, ItemStatus status)
    {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("甲测试教材" + System.nanoTime() % 100000);
        item.setDescription("下单锁定测试用商品");
        item.setPrice(new BigDecimal("18.50"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(status);
        return items.save(item);
    }

    private String orderBody(String itemId)
    {
        return "{\"itemId\":\"" + itemId + "\",\"agreedDeliveryTime\":\"2099-12-01T10:00:00\",\"agreedDeliveryPlace\":\"图书馆一楼\"}";
    }

    private String createOrder(Session buyer, String itemId) throws Exception
    {
        String response = mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON).content(orderBody(itemId)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(response).path("data").path("id").asText();
    }

    private String publishBody(String title)
    {
        return "{\"categoryId\":\"cat-textbook\",\"title\":\"" + title + "\",\"description\":\"九成新教材\"," +
                "\"price\":20.00,\"itemCondition\":\"LIKE_NEW\",\"deliveryMethod\":\"IN_PERSON\"}";
    }

    // ============================ O1 下单锁定 ============================

    /** 正常路径：下单后商品被锁定为 RESERVED，订单快照价格/交付方式并回到待卖家确认 */
    @Test
    void o1_createOrder_reservesItemAndSnapshotsPrice() throws Exception
    {
        Session seller = register("20261001");
        Session buyer = register("20261002");
        Item it = item(seller.userId(), ItemStatus.LISTED);

        mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON).content(orderBody(it.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("PENDING_SELLER_CONFIRM"))
                .andExpect(jsonPath("$.data.price").value(18.50))
                .andExpect(jsonPath("$.data.sellerId").value(seller.userId()));

        assertEquals(ItemStatus.RESERVED, items.findById(it.getId()).orElseThrow().getStatus());
    }

    /** 需求约束：卖家不能给自己的商品下单（403 / code=2），且商品不能被锁住 */
    @Test
    void o1_sellerCannotBuyOwnItem() throws Exception
    {
        Session seller = register("20261003");
        Item it = item(seller.userId(), ItemStatus.LISTED);

        mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON).content(orderBody(it.getId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2));

        assertEquals(ItemStatus.LISTED, items.findById(it.getId()).orElseThrow().getStatus());
    }

    /** 需求约束：只有 LISTED 的商品能被下单，已锁定（RESERVED）的不能被第二个人再次下单 */
    @Test
    void o1_secondBuyerCannotOrderReservedItem() throws Exception
    {
        Session seller = register("20261004");
        Session buyer1 = register("20261005");
        Session buyer2 = register("20261006");
        Item it = item(seller.userId(), ItemStatus.LISTED);
        createOrder(buyer1, it.getId());

        mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer2.token())
                        .contentType(MediaType.APPLICATION_JSON).content(orderBody(it.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1));

        assertEquals(1, orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(buyer1.userId(), buyer1.userId()).size());
    }

    /** 需求约束：草稿商品不能被下单 */
    @Test
    void o1_draftItemCannotBeOrdered() throws Exception
    {
        Session seller = register("20261007");
        Session buyer = register("20261008");
        Item draft = item(seller.userId(), ItemStatus.DRAFT);

        mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON).content(orderBody(draft.getId())))
                .andExpect(status().isBadRequest());

        assertEquals(ItemStatus.DRAFT, items.findById(draft.getId()).orElseThrow().getStatus());
    }

    /** 需求约束（FR-06-06）：卖家拒绝后商品必须回到 LISTED，买家可以重新下单 */
    @Test
    void o1_releasedItemCanBeOrderedAgainAfterReject() throws Exception
    {
        Session seller = register("20261009");
        Session buyer1 = register("20261010");
        Session buyer2 = register("20261011");
        Item it = item(seller.userId(), ItemStatus.LISTED);
        String orderId = createOrder(buyer1, it.getId());
        mvc.perform(post("/api/orders/" + orderId + "/reject")
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"时间无法协调\"}"))
                .andExpect(status().isOk());
        assertEquals(ItemStatus.LISTED, items.findById(it.getId()).orElseThrow().getStatus());

        String secondOrder = createOrder(buyer2, it.getId());
        assertNotNull(secondOrder);
    }

    /**
     * 需求约束（失败处理）：服务层在最坏情况下（参数校验未覆盖的写库失败）也必须保证没有半成品订单。
     * 绕过 Controller 直接调用 {@code OrderService.create}，模拟一个能通过参数校验但写库失败的入参，
     * 断言商品状态不残留 RESERVED —— 这条用例用来验证事务边界本身是否可靠。
     *
     * <p>这条用例同时也是“退回 AI 建议”的关键证据：AI 建议调整写库顺序以避免商品被锁死，
     * 但本用例在**未做任何修改**的原始代码上就能通过，说明事务本来就会正确回滚，原顺序不是缺陷。
     */
    @Test
    void bug_o1_serviceFailureDoesNotLeaveItemLocked() throws Exception
    {
        Session seller = register("20261021");
        Session buyer = register("20261022");
        Item it = item(seller.userId(), ItemStatus.LISTED);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> orderService.create(buyer.userId(),
                new com.campus.trade.api.OrderRequest(it.getId(), LocalDateTime.now().plusDays(1), "图书馆".repeat(200))));
        assertNotNull(ex.getMessage());
        // 关键：重新从库里读，才能发现失败路径是否已经把商品状态改脏
        assertEquals(ItemStatus.LISTED, items.findById(it.getId()).orElseThrow().getStatus(),
                "订单写库失败后商品不应残留为 RESERVED");
    }

    /**
     * 需求约束：同一买家不应重复下单。
     * 现状：商品被锁为 RESERVED 后第二单被状态校验挡住，不会产生重复订单（被间接保护），
     * 此用例固定当前可接受行为，防止回归。
     */
    @Test
    void o1_sameBuyerCannotDoubleOrderSameItem() throws Exception
    {
        Session seller = register("20261016");
        Session buyer = register("20261017");
        Item it = item(seller.userId(), ItemStatus.LISTED);
        createOrder(buyer, it.getId());

        mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON).content(orderBody(it.getId())))
                .andExpect(status().isBadRequest());
    }

    /** 需求约束（并发）：两人同时抢同一件商品，只能有一个人成功（PESSIMISTIC_WRITE 行锁 + 状态校验） */
    @Test
    void o1_concurrentOrdersOnlyOneSucceeds() throws Exception
    {
        Session seller = register("20261018");
        Session buyer1 = register("20261019");
        Session buyer2 = register("20261020");
        Item it = item(seller.userId(), ItemStatus.LISTED);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (Session buyer : List.of(buyer1, buyer2))
        {
            futures.add(pool.submit((Callable<Void>) () ->
            {
                start.await();
                try
                {
                    int code = mvc.perform(post("/api/orders")
                                    .header("Authorization", "Bearer " + buyer.token())
                                    .contentType(MediaType.APPLICATION_JSON).content(orderBody(it.getId())))
                            .andReturn().getResponse().getStatus();
                    if (code == 200)
                        ok.incrementAndGet();
                    else
                        failed.incrementAndGet();
                }
                catch (Exception ignored)
                {
                    failed.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures)
            f.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        long orderCount = orders.findAll().stream()
                .filter(o -> o.getItemId().equals(it.getId()) && o.getStatus() == OrderStatus.PENDING_SELLER_CONFIRM)
                .count();
        assertEquals(1, orderCount, "同一商品同时只能产生一张待确认订单");
        assertEquals(1, ok.get(), "并发下单只应有一个成功，另一个应因商品已锁定而失败");
        assertEquals(ItemStatus.RESERVED, items.findById(it.getId()).orElseThrow().getStatus());
    }

    // ============================ I1 发布 + 提交审核 ============================

    /** 正常路径：发布落库为 DRAFT，且不会出现在集市（搜索只返回 LISTED） */
    @Test
    void i1_createSavesDraftAndIsNotListed() throws Exception
    {
        Session seller = register("20262001");
        String title = "甲发布草稿" + System.nanoTime() % 100000;
        String response = mvc.perform(post("/api/items")
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON).content(publishBody(title)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.sellerId").value(seller.userId()))
                .andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(response).path("data").path("id").asText();

        String search = mvc.perform(get("/api/items").param("q", title)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertEquals(0, mapper.readTree(search).path("data").size(), "草稿不应出现在集市搜索结果里");
        assertNotNull(id);
    }

    /** 需求约束：分类不存在时发布应失败（400），不能产生脏数据 */
    @Test
    void i1_createWithUnknownCategoryFails() throws Exception
    {
        Session seller = register("20262002");
        mvc.perform(post("/api/items")
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":\"cat-not-exist\",\"title\":\"不存在的分类商品\",\"description\":\"描述\",\"price\":20.00,\"itemCondition\":\"LIKE_NEW\",\"deliveryMethod\":\"IN_PERSON\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1));
    }

    /** 需求约束：价格 0.10~5000.00、标题 4~40 字的入参校验（@Valid 生效） */
    @Test
    void i1_createRejectsOutOfRangePriceAndTitle() throws Exception
    {
        Session seller = register("20262003");
        mvc.perform(post("/api/items")
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":\"cat-textbook\",\"title\":\"短\",\"description\":\"描述\",\"price\":0.01,\"itemCondition\":\"LIKE_NEW\",\"deliveryMethod\":\"IN_PERSON\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/items")
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publishBody("价格超限的商品").replace("20.00", "99999.00")))
                .andExpect(status().isBadRequest());
    }

    /** 正常路径：本人提交审核后进入 PENDING_REVIEW 并记录提交时间 */
    @Test
    void i1_submitMovesToPendingReview() throws Exception
    {
        Session seller = register("20262004");
        Item draft = item(seller.userId(), ItemStatus.DRAFT);

        mvc.perform(post("/api/items/" + draft.getId() + "/submit")
                        .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        Item after = items.findById(draft.getId()).orElseThrow();
        assertEquals(ItemStatus.PENDING_REVIEW, after.getStatus());
        assertNotNull(after.getPublishedAt(), "提交审核时应记录 publishedAt");
    }

    /** 需求约束：只有卖家本人能提交（其他人 403），且商品状态不变 */
    @Test
    void i1_otherUserCannotSubmit() throws Exception
    {
        Session seller = register("20262005");
        Session other = register("20262006");
        Item draft = item(seller.userId(), ItemStatus.DRAFT);

        mvc.perform(post("/api/items/" + draft.getId() + "/submit")
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2));
        assertEquals(ItemStatus.DRAFT, items.findById(draft.getId()).orElseThrow().getStatus());
    }

    /** 需求约束：待审核商品不能重复提交 */
    @Test
    void i1_cannotResubmitAlreadyPendingItem() throws Exception
    {
        Session seller = register("20262007");
        Item pending = item(seller.userId(), ItemStatus.PENDING_REVIEW);

        mvc.perform(post("/api/items/" + pending.getId() + "/submit")
                        .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isBadRequest());
    }

    /** 需求约束（业务连续性）：审核通过后商品进入 LISTED，随后应当可以被下单 —— 验证 I1 与 O1 的衔接 */
    @Test
    void i1_listedAfterAuditCanBeOrdered() throws Exception
    {
        Session seller = register("20262008");
        Session buyer = register("20262009");
        Item draft = item(seller.userId(), ItemStatus.DRAFT);
        itemService.submit(draft.getId(), seller.userId());
        itemService.audit(draft.getId(), "admin-account", new com.campus.trade.api.AuditRequest(true, null));
        assertEquals(ItemStatus.LISTED, items.findById(draft.getId()).orElseThrow().getStatus());

        String orderId = createOrder(buyer, draft.getId());
        assertNotNull(orderId);
        assertEquals(ItemStatus.RESERVED, items.findById(draft.getId()).orElseThrow().getStatus());
    }

    /** 需求约束（副作用）：被驳回后重新提交应刷新 publishedAt */
    @Test
    void passes_i1_resubmitAfterRejectRefreshesPublishedAt() throws Exception
    {
        Session seller = register("20262010");
        Item rejected = item(seller.userId(), ItemStatus.REJECTED);
        LocalDateTime old = LocalDateTime.now().minusDays(3);
        rejected.setPublishedAt(old);
        rejected.setRejectReason("图片不清晰");
        items.save(rejected);

        mvc.perform(post("/api/items/" + rejected.getId() + "/submit")
                        .header("Authorization", "Bearer " + seller.token()))
                .andExpect(status().isOk());

        Item after = items.findById(rejected.getId()).orElseThrow();
        assertEquals(ItemStatus.PENDING_REVIEW, after.getStatus());
        assertTrue(after.getPublishedAt().isAfter(old), "重新提交应刷新提交时间");
    }

    /** 可维护性 / 副作用可观察性：详情接口会把浏览量加一 */
    @Test
    void passes_i1_detailIncrementsViewCount() throws Exception
    {
        Session seller = register("20262011");
        Item listed = item(seller.userId(), ItemStatus.LISTED);
        int before = items.findById(listed.getId()).orElseThrow().getViewCount();

        mvc.perform(get("/api/items/" + listed.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.viewCount").value(before + 1));
    }
}
