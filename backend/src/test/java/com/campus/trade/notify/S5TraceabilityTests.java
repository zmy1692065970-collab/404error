package com.campus.trade.notify;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 需求可追踪性自检（对应架构 §16.1「测试代码需进一步关联 AC-01~AC-42」、
 * ADR-04「对照 V2.5 §9 状态转换表逐条核对」）。
 *
 * <p>本类不启动 Spring 上下文，只做两件事：</p>
 * <ol>
 *   <li>校验代码里的 44 条状态转换目录完整、编号不重不漏，且每条都标注了通知接收方与实现状态；</li>
 *   <li>校验 {@code docs/S5-需求覆盖矩阵.md} 与代码目录一致：44 条转换编号与 AC-01~AC-42 全部出现，
 *       防止“文档写了、代码漏了”或“代码改了、矩阵没跟上”。</li>
 * </ol>
 */
class S5TraceabilityTests
{
    /** 目录中应当出现的 44 条转换编号 */
    private static final List<String> EXPECTED_CODES = buildExpectedCodes();

    private static List<String> buildExpectedCodes()
    {
        List<String> codes = new ArrayList<>();
        for (int i = 1; i <= 13; i++)
            codes.add(String.format("SMI-01-ST-%02d", i));
        for (int i = 14; i <= 25; i++)
            codes.add(String.format("SMO-01-ST-%02d", i));
        for (int i = 26; i <= 35; i++)
            codes.add(String.format("SMRP-01-ST-%02d", i));
        for (int i = 36; i <= 44; i++)
            codes.add(String.format("SMU-01-ST-%02d", i));
        return List.copyOf(codes);
    }

    /** 已接入 S5 通知采集的转换（数量与内容一起锁定，防止无意改动） */
    private static final Set<String> EXPECTED_WIRED = Set.of(
            "SMI-01-ST-02", "SMI-01-ST-03", "SMI-01-ST-04", "SMI-01-ST-05",
            "SMI-01-ST-06", "SMI-01-ST-08", "SMI-01-ST-09",
            "SMO-01-ST-14", "SMO-01-ST-15", "SMO-01-ST-16", "SMO-01-ST-17", "SMO-01-ST-18", "SMO-01-ST-19",
            "SMRP-01-ST-26", "SMRP-01-ST-29", "SMRP-01-ST-30");

    /** 44 条转换一条不少、编号不重复 */
    @Test
    void catalogCoversAllFortyFourTransitions()
    {
        assertEquals(44, NotificationTemplates.TRANSITIONS.size(), "V2.5 共 44 条状态转换");
        Set<String> codes = new LinkedHashSet<>();
        for (NotificationTemplates.TransitionSpec spec : NotificationTemplates.TRANSITIONS)
            assertTrue(codes.add(spec.code()), "转换编号重复：" + spec.code());
        assertEquals(EXPECTED_CODES, new ArrayList<>(codes), "转换编号集合应与 SRS V2.5 §9.4 完全一致");
    }

    /** 每条转换都写明对象、接收方与实现状态；已接入的必须有事件类型 */
    @Test
    void everyTransitionDeclaresRecipientAndStatus()
    {
        for (NotificationTemplates.TransitionSpec spec : NotificationTemplates.TRANSITIONS)
        {
            assertNotNull(spec.objectName(), spec.code() + " 缺少对象名");
            assertNotNull(spec.recipient(), spec.code() + " 缺少通知接收方");
            assertNotNull(spec.status(), spec.code() + " 缺少实现状态");
            assertTrue(List.of(NotificationTemplates.WIRED, NotificationTemplates.PREPARED, NotificationTemplates.NOT_REQUIRED)
                    .contains(spec.status()), spec.code() + " 的实现状态取值非法：" + spec.status());
            if (NotificationTemplates.WIRED.equals(spec.status()))
                assertNotNull(spec.eventType(), spec.code() + " 标注已接入但未给出事件类型");
        }
    }

    /** 已接入集合与预期一致（本分支实际接线的转换） */
    @Test
    void wiredTransitionsMatchImplementedEmitters()
    {
        Set<String> wired = new LinkedHashSet<>();
        for (NotificationTemplates.TransitionSpec spec : NotificationTemplates.TRANSITIONS)
            if (NotificationTemplates.WIRED.equals(spec.status()))
                wired.add(spec.code());
        assertEquals(EXPECTED_WIRED, wired, "已接入的转换集合应与实际发射点一致");
    }

    /** 覆盖矩阵文档必须与代码目录一致，并覆盖 AC-01~AC-42 */
    @Test
    void coverageMatrixDocumentListsAllTransitionsAndAcceptanceCriteria() throws IOException
    {
        Path matrix = locate("S5-需求覆盖矩阵.md");
        String text = Files.readString(matrix, StandardCharsets.UTF_8);
        for (String code : EXPECTED_CODES)
            assertTrue(text.contains(code), "覆盖矩阵缺少状态转换：" + code);
        for (int i = 1; i <= 42; i++)
        {
            String ac = String.format("AC-%02d", i);
            assertTrue(text.contains(ac), "覆盖矩阵缺少验收标准：" + ac);
        }
        // 已接入的转换必须在矩阵里指向具体用例或说明
        for (String code : EXPECTED_WIRED)
            assertTrue(text.contains(code), "覆盖矩阵缺少已接入的转换：" + code);
    }

    /** 实现说明文档存在，且写明“外部通道未开通”与“1/5/30 分钟退避”两个关键结论 */
    @Test
    void implementationDocStatesKeyDecisions() throws IOException
    {
        Path doc = locate("S5-通知与部署实现说明.md");
        String text = Files.readString(doc, StandardCharsets.UTF_8);
        assertTrue(text.contains("1 / 5 / 30"), "应明确退避重试策略");
        assertTrue(text.contains("未开通"), "应明确外部通知通道未开通（Q-08）");
        assertTrue(text.contains("event_outbox"), "应说明 outbox 表与写入时机");
    }

    /** 在 backend 模块目录下向上找 docs/ 目录 */
    private Path locate(String fileName) throws IOException
    {
        List<Path> candidates = List.of(
                Paths.get("..", "docs", fileName),
                Paths.get("docs", fileName),
                Paths.get("..", "..", "docs", fileName));
        for (Path candidate : candidates)
            if (Files.exists(candidate))
                return candidate;
        throw new IOException("找不到文档：" + fileName + "（已尝试 " + candidates + "）");
    }
}
