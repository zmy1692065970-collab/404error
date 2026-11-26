package com.campus.trade.notify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TC-部署-01 的自动化部分：健康检查区分「存活」与「依赖可用」（§15.3），
 * 且探针不需要登录即可调用（部署脚本、容器探针的前提）。
 *
 * <p>备份恢复与干净环境启动属于需要真实进程/文件的验收项，由
 * {@code scripts/s5-clean-deploy.ps1}、{@code scripts/s5-backup-db.ps1}、
 * {@code scripts/s5-restore-db.ps1} 执行，原始输出保存在 {@code evidence/s5/}。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class S5HealthTests
{
    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    Environment environment;

    /** 存活探针：无需鉴权，固定返回 UP */
    @Test
    void liveProbeIsPublicAndUp() throws Exception
    {
        String body = mvc.perform(get("/api/health/live")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode json = mapper.readTree(body);
        assertEquals("UP", json.path("status").asText());
        assertTrue(!json.path("app").asText().isBlank());
    }

    /** 就绪探针：数据库可用时 200 且 checks.database=UP */
    @Test
    void readyProbeChecksDatabase() throws Exception
    {
        String body = mvc.perform(get("/api/health/ready")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode json = mapper.readTree(body);
        assertEquals("UP", json.path("status").asText());
        assertEquals("UP", json.path("checks").path("database").asText());
    }

    /** 部署信息：通知通道与任务参数可查（不泄露密钥/连接串） */
    @Test
    void infoExposesNotificationParametersWithoutSecrets() throws Exception
    {
        String body = mvc.perform(get("/api/health/info")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode json = mapper.readTree(body);
        assertTrue(Arrays.asList(environment.getActiveProfiles()).contains("demo"), "应能查到当前激活的 profile");
        assertEquals("IN_APP", json.path("notification").path("channel").asText());
        assertEquals("1,5,30", json.path("notification").path("backoffMinutes").asText());
        assertTrue(!body.toLowerCase().contains("secret"), "部署信息不得包含密钥类字段");
        assertTrue(!body.toLowerCase().contains("password"), "部署信息不得包含口令类字段");
    }
}
