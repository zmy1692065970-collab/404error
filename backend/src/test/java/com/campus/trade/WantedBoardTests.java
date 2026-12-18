package com.campus.trade;

import com.campus.trade.domain.*;
import com.campus.trade.api.BusinessError;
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
    @Autowired org.springframework.jdbc.core.JdbcTemplate db;
    @Autowired UserRepository users;
    @Autowired ItemRepository items;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;

    @org.springframework.boot.test.mock.mockito.MockBean com.campus.trade.service.ItemMediaStore media;

    @Test void wantedReferencePhotosAreOptionalOrderedAndValidatedBeforePublishing() throws Exception {
        var owner = student();
        var peer = student();
        var form = new org.springframework.mock.web.MockMultipartFile("post", "post.json", "application/json",
                json.writeValueAsBytes(Map.of("title", "求购画筒参考款", "description", "参考图中的背带", "budget", 25)));
        var pixels = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var stream = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(pixels, "png", stream);
        var first = new org.springframework.mock.web.MockMultipartFile("images", "first.png", "image/png", stream.toByteArray());
        stream.reset();
        pixels.setRGB(0, 0, 0xffffff);
        javax.imageio.ImageIO.write(pixels, "png", stream);
        var second = new org.springframework.mock.web.MockMultipartFile("images", "second.png", "image/png", stream.toByteArray());
        var invalid = new org.springframework.mock.web.MockMultipartFile("images", "broken.png", "image/png", new byte[]{1, 2});
        String board = "/api/wanted";
        send(owner, multipart(board).file(form).file(first).file(invalid), null).andExpect(status().isBadRequest());
        send(owner, multipart(board).file(form).file(first).file(first).file(first).file(first), null).andExpect(status().isBadRequest());
        org.mockito.Mockito.doThrow(BusinessError.upload("图片上传失败"))
                .doNothing().when(media).put(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
        send(owner, multipart(board).file(form).file(first), null).andExpect(status().isBadGateway());
        send(owner, get(board).param("mine", "true"), null).andExpect(jsonPath("$.data.items").isEmpty());
        var sha = java.security.MessageDigest.getInstance("SHA-256");
        String firstKey = java.util.HexFormat.of().formatHex(sha.digest(first.getBytes()));
        String secondKey = java.util.HexFormat.of().formatHex(sha.digest(second.getBytes()));
        org.mockito.Mockito.when(media.url(firstKey)).thenReturn("/photos/first");
        org.mockito.Mockito.when(media.url(secondKey)).thenReturn("/photos/second");
        send(owner, multipart(board).file(form).file(first).file(second), null).andExpect(status().isOk());
        send(peer, get(board), null).andExpect(jsonPath("$.data.items[0].imageUrls[0]").value("/photos/first"))
                .andExpect(jsonPath("$.data.items[0].imageUrls[1]").value("/photos/second"));
    }

    UserAccount student() {
        return users.save(new UserAccount(UUID.randomUUID().toString().substring(0,8), "同学", "测试同学", "学院", "unused", Role.STUDENT).markDemoVerified());
    }
    ResultActions send(UserAccount user, MockHttpServletRequestBuilder req, Object body) throws Exception {
        req.header("Authorization", "Bearer " + jwt.token(user));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        return mvc.perform(req);
    }
    @Test void wantedConversationPrecedesListingAndUsesRegularCheckout() throws Exception {
        var buyer = student(); var seller = student(); var stranger = student();
        String board = "/api/wanted";
        var form = Map.of("title","求购线性代数教材","description","第五版","budget",30);
        var published = send(buyer, post(board), form).andExpect(status().isOk()).andReturn();
        String id = json.readTree(published.getResponse().getContentAsByteArray()).at("/data/id").asText();
        send(buyer, get(board).param("mine", "true"), null).andExpect(jsonPath("$.data.items[0].imageUrls").isEmpty());
        String inbox = board + "/" + id + "/consultations";
        send(buyer, post(inbox), null).andExpect(status().isBadRequest());
        var opened = send(seller, post(inbox), null).andExpect(status().isOk()).andReturn();
        String thread = json.readTree(opened.getResponse().getContentAsByteArray()).at("/data/id").asText();
        send(seller, post(inbox), null).andExpect(jsonPath("$.data.id").value(thread));
        send(buyer, get(inbox), null).andExpect(jsonPath("$.data").isEmpty());
        String path = "/api/consultations/" + thread;
        var item = new Item(); item.setSellerId(seller.getId()); item.setCategoryId("cat-textbook");
        item.setTitle("线性代数教材"); item.setPrice(BigDecimal.TEN); item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED); item = items.save(item);
        var link = Map.of("itemId",item.getId());
        db.update("INSERT INTO wanted_reply(post_id,item_id) VALUES(?,?)", id, item.getId());
        send(buyer, get(board).param("mine","true"), null).andExpect(jsonPath("$.data.items[0].replyCount").value(0));
        send(stranger, get(inbox), null).andExpect(jsonPath("$.data").isEmpty());
        send(stranger, get(path + "/messages"), null).andExpect(status().isNotFound());
        var otherItem = new Item(); otherItem.setSellerId(stranger.getId()); otherItem.setCategoryId("cat-textbook");
        otherItem.setTitle("其他同学的教材"); otherItem.setPrice(BigDecimal.TEN); otherItem.setStatus(ItemStatus.LISTED);
        items.save(otherItem);
        send(seller, post(path + "/items"), Map.of("itemId", otherItem.getId())).andExpect(status().isForbidden());
        send(buyer, post(path + "/items"), link).andExpect(status().isNotFound());
        item.setStatus(ItemStatus.PENDING_REVIEW); item = items.save(item);
        send(seller, post(path + "/items"), link).andExpect(status().isNotFound());
        item.setStatus(ItemStatus.LISTED); item = items.save(item);
        for (int i = 0; i < 2; i++) send(seller, post(path + "/items"), link).andExpect(status().isOk());
        send(buyer, get(inbox), null).andExpect(jsonPath("$.data[0].unreadCount").value(1));
        send(buyer, get("/api/consultations/unread-count"), null).andExpect(jsonPath("$.data").value(1));
        send(buyer, get(path + "/messages"), null).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].sharedItemId").value(item.getId()));
        send(buyer, get(board).param("mine","true"), null).andExpect(jsonPath("$.data.items[0].replyCount").value(1));
        send(buyer, get("/api/items/"+item.getId()), null).andExpect(jsonPath("$.data.status").value("LISTED"));
        send(buyer, post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString()),
                Map.of("itemId",item.getId(),"expectedPrice",10,"agreedDeliveryTime",java.time.LocalDateTime.now().plusDays(1).toString(),"agreedDeliveryPlace","图书馆"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("PENDING_SELLER_CONFIRM"));
        send(buyer, get(path + "/messages"), null).andExpect(jsonPath("$.data[0].itemStatus").value("RESERVED"));
        send(buyer, put(board + "/" + id + "/close"), null).andExpect(status().isOk());
        send(stranger, post(inbox), null).andExpect(status().isConflict());
        send(seller, post(path + "/items"), link).andExpect(status().isConflict());
    }
}
