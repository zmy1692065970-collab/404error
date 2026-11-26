package com.campus.trade.notify;

import com.campus.trade.domain.DeliveryMethod;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemCondition;
import com.campus.trade.domain.ItemStatus;
import com.campus.trade.repo.ItemRepository;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 举报类通知（SMRP-01-ST-26 / ST-29 / ST-30）的用例，对应 FR-11-01「举报受理与处置要通知」、
 * DD-20 / D-03「不得披露举报人身份」、Q-21「通知摘要另行生成」。
 *
 * <p>三条转换没有业务方法入口（举报创建只落库、管理员处理只改状态），由
 * {@link StateChangeScannerJob} 按举报单状态补偿采集，因此用例里显式调用 {@code scanOnce()}，
 * 再用投递循环断言“有限步内送达”。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class S5ReportNotificationTests
{
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    ItemRepository items;
    @Autowired
    NotificationRepository notifications;
    @Autowired
    NotificationDispatcher dispatcher;
    @Autowired
    StateChangeScannerJob scannerJob;

    private record Session(String token, String userId, String studentId)
    {
    }

    private Session register(String studentId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of("studentId", studentId, "nickname", "举报" + studentId.substring(studentId.length() - 4),
                "realName", "举报测试", "college", "计算机学院", "password", "password123"));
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

    private Item listedItem(String sellerId)
    {
        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId("cat-textbook");
        item.setTitle("举报测试教材" + System.nanoTime() % 10000);
        item.setDescription("用于举报通知测试的商品");
        item.setPrice(new BigDecimal("18.00"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        return items.save(item);
    }

    /** 提交一条“举报商品”的举报，返回举报单 id */
    private String createReport(Session reporter, String itemId) throws Exception
    {
        String body = mapper.writeValueAsString(Map.of("reportedItemId", itemId, "reportType", "虚假描述",
                "description", "实物与图片明显不符"));
        String response = mvc.perform(post("/api/reports").header("Authorization", "Bearer " + reporter.token())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(response).path("data").path("id").asText();
    }

    /** 扫描补偿 + 有限轮投递，返回累计投递条数（通知是异步的，只断言最终送达） */
    private int scanAndDeliver()
    {
        assertNotNull(scannerJob.scanOnce());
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

    /** 某人收到的、与某条举报单相关的通知 */
    private java.util.List<Notification> noticesOf(Session owner, String reportId)
    {
        return notifications.findByRecipientIdOrderByCreatedAtDesc(owner.userId(), PageRequest.of(0, 200)).getContent()
                .stream().filter(n -> reportId.equals(n.getRefId())).toList();
    }

    /** 管理员处理举报：effective=true 记违规成立（EFFECTIVE），false 记驳回（DISMISSED） */
    private void resolveReport(String reportId, boolean effective) throws Exception
    {
        String adminToken = login("90000001", "admin123");
        mvc.perform(post("/api/admin/reports/" + reportId + "/resolve")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("effective", String.valueOf(effective)))
                .andExpect(status().isOk());
    }

    /**
     * SMRP-01-ST-26：举报受理后通知被举报人（这里是商品卖家），
     * 且通知正文**不含举报人的任何身份信息**；举报人在受理阶段不收到通知。
     */
    @Test
    void reportedUserIsNotifiedWithoutReporterIdentity() throws Exception
    {
        Session seller = register("24600701");
        Session reporter = register("24600702");
        Item item = listedItem(seller.userId());
        String reportId = createReport(reporter, item.getId());

        scanAndDeliver();
        java.util.List<Notification> sellerNotices = noticesOf(seller, reportId);
        assertEquals(1, sellerNotices.size(), "被举报人应恰好收到一条举报知情通知");
        Notification notice = sellerNotices.get(0);
        assertEquals(NotificationTemplates.REPORT_SUBMITTED, notice.getTemplateCode());
        assertEquals("SMRP-01-ST-26", notice.getTransitionCode());
        assertTrue(notice.getContent().contains("不披露举报人"), "正文应说明不披露举报人");

        // 隐私：正文里不能出现举报人的用户 id、学号、昵称，也不能出现举报时间
        assertFalse(notice.getContent().contains(reporter.userId()), "通知不得包含举报人用户 id");
        assertFalse(notice.getContent().contains(reporter.studentId()), "通知不得包含举报人学号");
        assertFalse(notice.getContent().contains("举报" + reporter.studentId().substring(reporter.studentId().length() - 4)),
                "通知不得包含举报人昵称");

        // 受理阶段只通知被举报人
        assertEquals(0, noticesOf(reporter, reportId).size(), "受理阶段不应通知举报人");
    }

    /** SMRP-01-ST-29：核实后认定不构成违规 → 双方各收到一条结论通知 */
    @Test
    void dismissedReportNotifiesBothSides() throws Exception
    {
        Session seller = register("24600703");
        Session reporter = register("24600704");
        Item item = listedItem(seller.userId());
        String reportId = createReport(reporter, item.getId());
        scanAndDeliver();

        resolveReport(reportId, false);
        scanAndDeliver();

        java.util.List<Notification> sellerNotices = noticesOf(seller, reportId).stream()
                .filter(n -> NotificationTemplates.REPORT_DISMISSED.equals(n.getTemplateCode())).toList();
        java.util.List<Notification> reporterNotices = noticesOf(reporter, reportId).stream()
                .filter(n -> NotificationTemplates.REPORT_DISMISSED.equals(n.getTemplateCode())).toList();
        assertEquals(1, sellerNotices.size(), "被举报人应收到驳回结论");
        assertEquals(1, reporterNotices.size(), "举报人应收到驳回结论");
        assertEquals("SMRP-01-ST-29", reporterNotices.get(0).getTransitionCode());
        assertTrue(reporterNotices.get(0).getContent().contains("不足以认定违规"), "举报人通知应说明未认定违规");
        assertTrue(reporterNotices.get(0).getTitle().contains("未构成违规"), "举报人通知标题应给出明确结论");
    }

    /** SMRP-01-ST-30：违规成立并处置 → 通知被处置人，且仍不披露举报人 */
    @Test
    void sanctionedReportNotifiesReportedUserWithoutReporterIdentity() throws Exception
    {
        Session seller = register("24600705");
        Session reporter = register("24600706");
        Item item = listedItem(seller.userId());
        String reportId = createReport(reporter, item.getId());
        scanAndDeliver();

        resolveReport(reportId, true);
        scanAndDeliver();

        java.util.List<Notification> sanctionNotices = noticesOf(seller, reportId).stream()
                .filter(n -> NotificationTemplates.REPORT_SANCTIONED.equals(n.getTemplateCode())).toList();
        assertEquals(1, sanctionNotices.size(), "被处置人应收到处置结果通知");
        Notification notice = sanctionNotices.get(0);
        assertEquals("SMRP-01-ST-30", notice.getTransitionCode());
        assertTrue(notice.getContent().contains("不披露举报人"), "处置通知同样不得披露举报人");
        assertFalse(notice.getContent().contains(reporter.studentId()), "处置通知不得包含举报人学号");
    }
}
