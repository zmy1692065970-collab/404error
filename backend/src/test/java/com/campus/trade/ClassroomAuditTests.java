package com.campus.trade;

import com.campus.trade.domain.AuditRecord;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemStatus;
import com.campus.trade.repo.AuditRepository;
import com.campus.trade.repo.ItemRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class ClassroomAuditTests {
    @Autowired MockMvc mvc;
    @Autowired ItemRepository items;
    @Autowired AuditRepository audits;

    private Item pendingItem() {
        Item item = new Item();
        item.setSellerId("practice-seller");
        item.setCategoryId("cat-textbook");
        item.setTitle("Practice textbook");
        item.setDescription("Classroom fixture");
        item.setPrice(new BigDecimal("25.00"));
        item.setStatus(ItemStatus.PENDING_REVIEW);
        return items.save(item);
    }

    private List<AuditRecord> records(String itemId) {
        return audits.findAll().stream().filter(row -> itemId.equals(row.getItemId())).toList();
    }

    @Test
    void onlyIndependentReviewerCanApprove() throws Exception {
        Item item = pendingItem();
        String path = "/api/admin/items/" + item.getId() + "/audit";
        var approve = "{\"approved\":true}";
        mvc.perform(post(path).with(user("practice-student").roles("STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isForbidden());
        mvc.perform(post(path).with(user(item.getSellerId()).roles("AUDITOR"))
                .contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isForbidden());
        assertEquals(ItemStatus.PENDING_REVIEW, items.findById(item.getId()).orElseThrow().getStatus());
        assertTrue(records(item.getId()).isEmpty());
        mvc.perform(post(path).with(user("practice-reviewer").roles("AUDITOR"))
                .contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isOk());
        var saved = items.findById(item.getId()).orElseThrow();
        assertEquals(ItemStatus.LISTED, saved.getStatus());
        assertNotNull(saved.getListedAt());
        var rows = records(item.getId());
        assertEquals(1, rows.size());
        assertEquals("practice-reviewer", rows.get(0).getAuditorId());
        assertTrue(rows.get(0).isApproved());
        // 已经上架的商品不能被同一个请求再次审核。
        mvc.perform(post(path).with(user("practice-reviewer").roles("AUDITOR"))
                .contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isBadRequest());
        assertEquals(1, records(item.getId()).size());
        assertEquals(ItemStatus.LISTED, items.findById(item.getId()).orElseThrow().getStatus());
    }

    @Test
    void baselineAcceptsRejectionWithoutReason() throws Exception {
        Item item = pendingItem();
        mvc.perform(post("/api/admin/items/{id}/audit", item.getId()).with(user("practice-reviewer").roles("AUDITOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":false}"))
                .andExpect(status().isOk());
        var saved = items.findById(item.getId()).orElseThrow();
        assertEquals(ItemStatus.REJECTED, saved.getStatus());
        assertNull(saved.getRejectReason());
        var rows = records(item.getId());
        assertEquals(1, rows.size());
        assertFalse(rows.get(0).isApproved());
        assertNull(rows.get(0).getRejectReason());
    }

    @Test
    void rejectionWithReasonPersistsMatchingAuditTrail() throws Exception {
        Item item = pendingItem();
        String reason = "封面与描述不符";
        String body = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                java.util.Map.of("approved", false, "rejectReason", reason));
        mvc.perform(post("/api/admin/items/{id}/audit", item.getId()).with(user("practice-reviewer").roles("AUDITOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        Item saved = items.findById(item.getId()).orElseThrow();
        assertEquals(ItemStatus.REJECTED, saved.getStatus());
        assertEquals(reason, saved.getRejectReason());
        var rows = records(item.getId());
        assertEquals(1, rows.size());
        assertEquals("practice-reviewer", rows.get(0).getAuditorId());
        assertFalse(rows.get(0).isApproved());
        assertEquals(reason, rows.get(0).getRejectReason());
        // 以卖家身份重新请求商品详情，验证审核理由能够从接口读回。
        mvc.perform(get("/api/items/{id}", item.getId()).with(user(item.getSellerId()).roles("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(item.getId()))
                .andExpect(jsonPath("$.data.rejectReason").value(reason));
    }
}
