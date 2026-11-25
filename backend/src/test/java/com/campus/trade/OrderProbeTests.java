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
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 取证探针：这几个用例不断言“应该怎样”，只把当前代码的真实反应打出来（PROBE 开头那几行），
 * 供报告第 3、4 问引用。用例本身保持通过，方便和整套回归一起跑。
 *
 * <p>跑法：cd backend; mvn -o test -Dtest=OrderProbeTests
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class OrderProbeTests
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

    /** 注册并登录一个账号，用于探针造数据 */
    private Session register(String studentId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of(
                "studentId", studentId,
                "nickname", "探针" + studentId.substring(studentId.length() - 4),
                "realName", "探针用户",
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

    private Item listedItem(String sellerId)
    {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("探针教材" + System.nanoTime() % 100000);
        item.setDescription("探针用商品");
        item.setPrice(new BigDecimal("18.50"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item);
    }

    /**
     * PROBE1：约定交付时间填一个过去的时刻，看后端接不接。
     * 需求上这个字段是“约定交付时间”，过去的时刻没有履约意义。
     */
    @Test
    void probePastDeliveryTime() throws Exception
    {
        Session seller = register("20265001");
        Session buyer = register("20265002");
        Item it = listedItem(seller.userId());

        MvcResult r = mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + buyer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":\"" + it.getId() + "\"," +
                                "\"agreedDeliveryTime\":\"2000-01-01T10:00:00\"," +
                                "\"agreedDeliveryPlace\":\"图书馆一楼\"}"))
                .andReturn();

        int code = r.getResponse().getStatus();
        String body = r.getResponse().getContentAsString();
        ItemStatus itemStatus = items.findById(it.getId()).orElseThrow().getStatus();
        long orderCount = orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(buyer.userId(), buyer.userId()).size();

        System.out.println("PROBE1 http=" + code + " item=" + itemStatus + " orders=" + orderCount
                + " timeInOrder=" + (body.contains("2000-01-01") ? "2000-01-01 (written as-is)" : "not-written"));
        assertNotNull(body);
    }

    /**
     * PROBE2：约定交付地点塞 600 字，超过 order_ticket 该列的长度上限，看错误怎么暴露。
     *
     * <p>注意：MockMvc 默认会把服务端异常直接抛出来（相当于真实 HTTP 下的 500），
     * 所以这里用 try/catch 接住，把异常类型和当时的商品状态打出来。
     */
    @Test
    void probeOverlongDeliveryPlace() throws Exception
    {
        Session seller = register("20265003");
        Session buyer = register("20265004");
        Item it = listedItem(seller.userId());
        String longPlace = "图书馆".repeat(200);

        String httpStatus;
        String errType = "none";
        try
        {
            int code = mvc.perform(post("/api/orders")
                            .header("Authorization", "Bearer " + buyer.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"itemId\":\"" + it.getId() + "\"," +
                                    "\"agreedDeliveryTime\":\"2099-12-01T10:00:00\"," +
                                    "\"agreedDeliveryPlace\":\"" + longPlace + "\"}"))
                    .andReturn().getResponse().getStatus();
            httpStatus = String.valueOf(code);
        }
        catch (Exception e)
        {
            Throwable root = e;
            while (root.getCause() != null) root = root.getCause();
            errType = root.getClass().getSimpleName();
            httpStatus = "500(exception thrown: " + root.getClass().getName() + ")";
            if (errType.contains("DataIntegrityViolation")) errType = "DataIntegrityViolationException";
        }

        ItemStatus itemStatus = items.findById(it.getId()).orElseThrow().getStatus();
        long orderCount = orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(buyer.userId(), buyer.userId()).size();

        System.out.println("PROBE2 http=" + httpStatus + " item=" + itemStatus + " orders=" + orderCount
                + " errorType=" + errType);
    }

    /**
     * PROBE3：校验失败（标题太短）时，响应体是不是项目约定的 {code,message,data} 信封。
     * 前端 client.js 是靠 payload.code 判断成败的。
     */
    @Test
    void probeValidationErrorShape() throws Exception
    {
        Session seller = register("20265005");

        MvcResult r = mvc.perform(post("/api/items")
                        .header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":\"cat-textbook\",\"title\":\"短\",\"description\":\"描述\"," +
                                "\"price\":20.00,\"itemCondition\":\"LIKE_NEW\",\"deliveryMethod\":\"IN_PERSON\"}"))
                .andReturn();

        int code = r.getResponse().getStatus();
        String body = r.getResponse().getContentAsString();
        boolean hasEnvelope = body.contains("\"code\"") && body.contains("\"message\"");
        String shape = body.length() > 160 ? body.substring(0, 160) + "..." : body;

        System.out.println("PROBE3 http=" + code + " envelope=" + hasEnvelope);
        System.out.println("PROBE3 body=" + shape);
        assertNotNull(body);
    }

    /**
     * PROBE4：同一件商品两人同时下单，看到底能成几单。
     */
    @Test
    void probeConcurrentOrdering() throws Exception
    {
        Session seller = register("20265006");
        Session buyer = register("20265007");
        Item it = listedItem(seller.userId());

        String body1 = "{\"itemId\":\"" + it.getId() + "\",\"agreedDeliveryTime\":\"2099-12-01T10:00:00\",\"agreedDeliveryPlace\":\"图书馆\"}";
        int first = mvc.perform(post("/api/orders")
                .header("Authorization", "Bearer " + buyer.token())
                .contentType(MediaType.APPLICATION_JSON).content(body1)).andReturn().getResponse().getStatus();
        int second = mvc.perform(post("/api/orders")
                .header("Authorization", "Bearer " + buyer.token())
                .contentType(MediaType.APPLICATION_JSON).content(body1)).andReturn().getResponse().getStatus();

        long cnt = orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(buyer.userId(), buyer.userId()).size();
        ItemStatus st = items.findById(it.getId()).orElseThrow().getStatus();
        System.out.println("PROBE4 first=" + first + " second=" + second + " orders=" + cnt + " item=" + st);
        assertNotNull(st);
    }
}
