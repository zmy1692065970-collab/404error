package com.campus.trade;

import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("demo")
class WantedBoardTests {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ItemRepository items;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;

    UserAccount student() {
        return users.save(new UserAccount(UUID.randomUUID().toString().substring(0,8), "同学", "测试同学", "学院", "unused", Role.STUDENT).markDemoVerified());
    }
    ResultActions send(UserAccount user, MockHttpServletRequestBuilder req, Object body) throws Exception {
        req.header("Authorization", "Bearer " + jwt.token(user));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        return mvc.perform(req);
    }
    @Test void recommendationIsOwnedListedAndUniqueAndClosedPostRejectsReplies() throws Exception {
        var buyer = student(); var seller = student(); var stranger = student();
        String board = "/api/wanted";
        var form = Map.of("title","求购线性代数教材","description","第五版","budget",30);
        var published = send(buyer, post(board), form).andExpect(status().isOk()).andReturn();
        String id = json.readTree(published.getResponse().getContentAsByteArray()).at("/data/id").asText();
        String replies = board + "/" + id + "/replies", close = board + "/" + id + "/close";
        var item = new Item(); item.setSellerId(seller.getId()); item.setCategoryId("cat-textbook");
        item.setTitle("线性代数教材"); item.setPrice(BigDecimal.TEN); item.setStatus(ItemStatus.LISTED); items.save(item);
        var link = Map.of("itemId",item.getId());
        send(stranger, post(replies), link).andExpect(status().isForbidden());
        send(buyer, post(replies), link).andExpect(status().isBadRequest());
        for (int i = 0; i < 2; i++) send(seller, post(replies), link).andExpect(status().isOk());
        send(buyer, get(replies), null).andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].itemId").value(item.getId()));
        send(buyer, get(board).param("mine","true"), null).andExpect(jsonPath("$.data.items[0].replyCount").value(1));
        item.setStatus(ItemStatus.RESERVED); items.save(item);
        send(buyer, get(replies), null).andExpect(jsonPath("$.data.length()").value(0));
        send(seller, post(replies), link).andExpect(status().isConflict());
        send(seller, put(close), null).andExpect(status().isNotFound());
        send(buyer, put(close), null).andExpect(status().isOk());
        send(seller, post(replies), link).andExpect(status().isConflict());
        send(buyer, get(board).param("mine","true"), null).andExpect(jsonPath("$.data.items[0].closed").value(true));
    }
}
