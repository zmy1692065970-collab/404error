package com.campus.trade;

import com.campus.trade.domain.*;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.security.JwtService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class ConsultationTests {
    private static final String BASE = "/api/consultations";
    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper mapper;
    @Autowired ItemRepository items;
    @Autowired UserRepository users;

    private UserAccount student(String number, String name) {
        return users.save(new UserAccount(number, name, name, "计算机学院", "unused", Role.STUDENT)
                .markDemoVerified());
    }

    private Item item(UserAccount seller, ItemStatus status) {
        var item = new Item();
        item.setSellerId(seller.getId());
        item.setCategoryId("cat-textbook");
        item.setTitle("公开教材");
        item.setDescription("用于测试的教材");
        item.setPrice(BigDecimal.TEN);
        item.setStatus(status);
        return items.save(item);
    }

    private ResultActions write(UserAccount user, String url, String field, String value) throws Exception {
        return mvc.perform(post(url).header("Authorization", "Bearer " + jwt.token(user))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(Map.of(field, value))));
    }

    private ResultActions read(UserAccount user, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + jwt.token(user)));
    }

    private String open(UserAccount buyer, Item item) throws Exception {
        var result = write(buyer, BASE, "itemId", item.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemId").value(item.getId()))
                .andExpect(jsonPath("$.data.peerNickname").value("卖家"));
        return mapper.readTree(result.andReturn().getResponse().getContentAsByteArray()).at("/data/id").asText();
    }

    @Test
    void onlyParticipantsCanReadOrSendAndHistoryKeepsTheListedTitle() throws Exception {
        var seller = student("20267701", "卖家");
        var buyer = student("20267702", "买家");
        var other = student("20267703", "第三人");
        var item = item(seller, ItemStatus.LISTED);
        String first = open(buyer, item);
        String second = open(buyer, item(seller, ItemStatus.LISTED));
        String messages = BASE + "/" + first + "/messages";
        write(buyer, messages, "content", "  可以面交吗？  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.senderId").value(buyer.getId()));
        write(seller, messages, "content", "可以").andExpect(status().isOk());
        write(buyer, messages, "content", "  ").andExpect(status().isBadRequest());
        write(buyer, messages, "content", "字".repeat(1001)).andExpect(status().isBadRequest());
        read(other, BASE).andExpect(jsonPath("$.data").isEmpty());
        read(other, messages).andExpect(status().isNotFound());
        write(other, messages, "content", "越权").andExpect(status().isNotFound());
        item.setTitle("草稿的新标题");
        item.setStatus(ItemStatus.DRAFT);
        items.save(item);
        read(seller, BASE).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(first))
                .andExpect(jsonPath("$.data[1].id").value(second))
                .andExpect(jsonPath("$.data[0].peerNickname").value("买家"));
        read(buyer, BASE).andExpect(jsonPath("$.data[0].itemTitle").value("公开教材"));
        buyer.setAccountStatus(AccountStatus.RESTRICTED);
        users.save(buyer);
        read(buyer, messages).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].content").value("可以面交吗？"))
                .andExpect(jsonPath("$.data[1].content").value("可以"));
        write(buyer, messages, "content", "不可发送").andExpect(status().isForbidden());
    }

    @Test
    void previewAndUnreadCountFollowOnlyMessagesSeenByTheirRecipient() throws Exception {
        var seller = student("20267708", "卖家");
        var buyer = student("20267709", "买家");
        String id = open(buyer, item(seller, ItemStatus.LISTED));
        String last = "";
        for (int i = 1; i <= 3; i++) {
            var reply = write(seller, BASE + "/" + id + "/messages", "content", "回复" + i).andExpect(status().isOk());
            last = mapper.readTree(reply.andReturn().getResponse().getContentAsByteArray()).at("/data/id").asText();
        }
        read(buyer, BASE).andExpect(jsonPath("$.data[0].unreadCount").value(3)).andExpect(jsonPath("$.data[0].lastMessage").value("回复3"));
        read(seller, BASE).andExpect(jsonPath("$.data[0].unreadCount").value(0));
        write(seller, BASE + "/" + id + "/messages", "content", "后来的一条");
        mvc.perform(put(BASE + "/" + id + "/read/" + last).header("Authorization", "Bearer " + jwt.token(buyer))).andExpect(status().isOk());
        read(buyer, BASE).andExpect(jsonPath("$.data[0].unreadCount").value(1));
    }

    @Test
    void openRequiresListedItemAndTwoEligibleStudents() throws Exception {
        var seller = student("20267704", "卖家");
        var buyer = student("20267705", "买家");
        write(buyer, BASE, "itemId", item(seller, ItemStatus.DRAFT).getId()).andExpect(status().isNotFound());
        var listed = item(seller, ItemStatus.LISTED);
        write(seller, BASE, "itemId", listed.getId()).andExpect(status().isBadRequest());
        seller.setAccountStatus(AccountStatus.RESTRICTED);
        users.save(seller);
        write(buyer, BASE, "itemId", listed.getId()).andExpect(status().isForbidden());
        buyer.setVerificationStatus(VerificationStatus.UNVERIFIED);
        users.save(buyer);
        write(buyer, BASE, "itemId", listed.getId()).andExpect(status().isForbidden());
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void simultaneousOpensReturnTheSameConsultation() throws Exception {
        var buyer = student("20267706", "买家");
        var listed = item(student("20267707", "卖家"), ItemStatus.LISTED);
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CyclicBarrier(2);
        Callable<String> task = () -> {
            ready.await(10, TimeUnit.SECONDS);
            return open(buyer, listed);
        };
        try {
            var first = executor.submit(task);
            var second = executor.submit(task);
            assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            read(buyer, BASE).andExpect(jsonPath("$.data.length()").value(1));
        } finally {
            executor.shutdownNow();
        }
    }
}
