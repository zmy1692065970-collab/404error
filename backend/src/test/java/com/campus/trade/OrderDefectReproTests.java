package com.campus.trade;

import com.campus.trade.domain.*;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 缺陷复现测试（评价证据）：这两个用例断言的是“按需求应当发生的行为”，
 * 在未修改的原始代码上**应当失败**，失败本身就是“已发现问题”的证据。
 *
 * <p><b>为什么单独成类：</b>本次实践的要求是“基于原始代码进行测试和运行，不修改最初文件的代码”。
 * 因此把“验证现有功能正常”的用例（{@link OrderLifecycleTests}，全绿）
 * 与“复现缺陷”的用例（本类，预期红）分开，避免把正常功能与已知缺陷混在同一个结果里，
 * 也便于对照评价结论。
 *
 * <p><b>运行方式：</b>
 * <pre>
 *   mvn -o test -Dtest=OrderDefectReproTests   → 预期 2 个失败（这是证据，不是环境问题）
 *   mvn -o test -Dtest=OrderLifecycleTests     → 预期全部通过（说明环境可用、现有功能正常）
 * </pre>
 *
 * <p><b>若未来修复了这两个缺陷</b>，本类会自动转为全绿，可作为回归测试保留。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class OrderDefectReproTests
{
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    ItemRepository items;
    @Autowired
    OrderRepository orders;

    private record Session(String token, String userId) {}

    /** 注册并登录一个学生账号（合成数据，每次运行现造，互不冲突） */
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

    /** 造一个在售（LISTED）商品 */
    private Item listedItem(String sellerId)
    {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("缺陷复现教材" + System.nanoTime() % 100000);
        item.setDescription("用于复现缺陷的商品");
        item.setPrice(new BigDecimal("18.50"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item);
    }

    // ===================================================================================
    // 缺陷 1（业务规则）：约定交付时间允许传入过去的时刻
    // ===================================================================================

    /**
     * 对应质量要求 R1：“约定交付时间”必须是将来要发生的事。
     *
     * <p><b>输入</b>：下单时 {@code agreedDeliveryTime} 传 {@code 2000-01-01T10:00:00}（早于当前时刻）。
     * <p><b>操作序列</b>：注册买家/卖家 → 造 LISTED 商品 → 买家带过去时间 POST /api/orders。
     * <p><b>按需求应当得到</b>：HTTP 400（参数/业务错误，code=1），提示交付时间需晚于当前时刻；
     * 商品必须保持 {@code LISTED}，不产生任何订单。
     * <p><b>还必须检查的副作用</b>：{@code item.status} 不能被改成 {@code RESERVED}；
     * {@code order_ticket} 不能多出记录 —— 否则就是“生成了一条无法履约的脏订单并锁死商品”。
     *
     * <p><b>原始代码的实际表现（缺陷）</b>：返回 HTTP 200，商品被锁成 RESERVED，
     * 并真的生成了一条 {@code PENDING_SELLER_CONFIRM} 订单。本用例因此失败。
     * <p><b>根因</b>：{@code OrderRequest} 的该字段只有 {@code @NotNull}，只保证“填了”，不保证“填得对”。
     * <p><b>改进建议（未在本次实践中修改源码，仅记录）</b>：加 {@code @Future}。
     */
    @Test
    void repro_o1_pastAgreedDeliveryTimeShouldBeRejected() throws Exception
    {
        Session seller = register("20263001");
        Session buyer = register("20263002");
        Item it = listedItem(seller.userId());

        int statusCode = mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":\"" + it.getId() + "\"," +
                                "\"agreedDeliveryTime\":\"2000-01-01T10:00:00\"," +
                                "\"agreedDeliveryPlace\":\"图书馆一楼\"}"))
                .andReturn().getResponse().getStatus();

        // ① 按需求：过去的时间必须被拒绝
        assertEquals(400, statusCode,
                "约定交付时间早于当前时刻，按需求应返回 400；实际返回 " + statusCode
                        + "（原始代码缺少 @Future 校验）");

        // ② 副作用检查：被拒绝的下单不得改动商品状态
        assertEquals(ItemStatus.LISTED, items.findById(it.getId()).orElseThrow().getStatus(),
                "下单被拒绝后商品必须仍为 LISTED，不能残留为 RESERVED");

        // ③ 副作用检查：不得产生任何订单
        assertTrue(orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(buyer.userId(), buyer.userId()).isEmpty(),
                "下单被拒绝不应产生订单");
    }

    // ===================================================================================
    // 缺陷 2（失败处理）：约定交付地点超长，数据库异常以 500 暴露给前端
    // ===================================================================================

    /**
     * 对应质量要求 R2：非法输入应被校验层拒绝为可解释的 400，而不是让数据库异常抛给用户。
     *
     * <p><b>输入</b>：{@code agreedDeliveryPlace} 传 600 个字符（
     * {@code order_ticket.agreed_delivery_place} 列长度上限为 255）。
     * <p><b>操作序列</b>：注册买家/卖家 → 造 LISTED 商品 → 买家带超长地点 POST /api/orders。
     * <p><b>按需求应当得到</b>：HTTP 400 / 422，提示输入超出长度限制；
     * 商品保持 {@code LISTED}，不产生订单，且响应体不应包含数据库内部信息。
     * <p><b>还必须检查的副作用</b>：{@code item.status} 不能被改成 {@code RESERVED}；
     * {@code order_ticket} 不能有半成品记录。
     *
     * <p><b>原始代码的实际表现（缺陷）</b>：返回 HTTP 500，异常为
     * {@code DataIntegrityViolationException: Value too long for column "AGREED_DELIVERY_PLACE ..."}，
     * 响应中还带出表名、列名与完整 SQL。本用例因此失败。
     * <p><b>但同时要说明</b>：{@code @Transactional} 让事务正确回滚，商品状态确实回到 LISTED，
     * 没有出现“商品被锁死却没有订单”的严重后果 —— 这一点由
     * {@code OrderLifecycleTests#bug_o1_serviceFailureDoesNotLeaveItemLocked} 单独验证并通过。
     * <p><b>改进建议（未在本次实践中修改源码，仅记录）</b>：加 {@code @Size(max = 255)}。
     */
    @Test
    void repro_o1_overlongDeliveryPlaceShouldNotExposeDatabaseError() throws Exception
    {
        Session seller = register("20263003");
        Session buyer = register("20263004");
        Item it = listedItem(seller.userId());
        String longPlace = "图书馆".repeat(200);   // 600 字符，超过列长度 255

        int statusCode = mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":\"" + it.getId() + "\"," +
                                "\"agreedDeliveryTime\":\"2099-12-01T10:00:00\"," +
                                "\"agreedDeliveryPlace\":\"" + longPlace + "\"}"))
                .andReturn().getResponse().getStatus();

        // ① 按需求：超长输入属于参数错误，应是 400/422，而不是 500（服务器内部错误）
        assertTrue(statusCode == 400 || statusCode == 422,
                "超长约定地点属于参数错误，应返回 400/422；实际返回 " + statusCode
                        + "（原始代码未做长度校验，数据库异常被直接暴露给前端）");

        // ② 副作用检查：失败的下单不得改动商品状态
        assertEquals(ItemStatus.LISTED, items.findById(it.getId()).orElseThrow().getStatus(),
                "下单失败后商品必须仍为 LISTED，不能残留为 RESERVED");

        // ③ 副作用检查：不得产生半成品订单
        assertTrue(orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(buyer.userId(), buyer.userId()).isEmpty(),
                "下单失败不应产生订单");
    }
}
