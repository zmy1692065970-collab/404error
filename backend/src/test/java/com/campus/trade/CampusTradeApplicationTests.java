package com.campus.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 冒烟测试：验证注册后能登录并拿到可用的 JWT，同时响应信封的 code 为 0。
 * 使用 demo profile，走内存 H2，不依赖外部数据库。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class CampusTradeApplicationTests
{
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    /** 注册 -> 登录 -> 断言 code=0 且 data.token 非空 */
    @Test
    void registrationAndLoginReturnJwt() throws Exception
    {
        String body = "{\"studentId\":\"20269999\",\"nickname\":\"测试同学\",\"realName\":\"测试同学\",\"college\":\"计算机学院\",\"password\":\"password123\"}";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"studentId\":\"20269999\",\"password\":\"password123\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode root = mapper.readTree(response);
        assert root.path("code").asInt() == 0;
        assert !root.path("data").path("token").asText().isBlank();
    }
}