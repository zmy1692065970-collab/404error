package com.campus.trade.api;

import com.campus.trade.domain.ReportTicket;
import com.campus.trade.repo.ReportRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 针对 ReportController.create() 的单元测试（分支 B7）。
 *
 * <p>复现的问题：请求里给的被举报对象 id 可以完全不存在，方法依然会落库生成举报单。
 *
 * <p>为什么这么测就够：ReportController 是「构造器注入 ReportRepository」的纯类，
 * 不需要 Spring 容器；把仓储换成 Mockito mock，就能精确观察
 * “有没有查存在性”和“有没有真的写库”。
 *
 * <p>注意：本类里 {@link #缺陷期望_举报不存在的商品应被拒绝()} 是【会失败】的测试——
 * 它的失败正是缺陷的证据；其余测试用来证明“其他分支没被误伤”。
 */
class ReportControllerExistenceTest
{
    /** 被 mock 掉的仓储：不连数据库，行为完全由 when(...) 决定 */
    private final ReportRepository reports = mock(ReportRepository.class);

    /** 被测对象：真实 Controller，依赖是假的仓储 */
    private final ReportController controller = new ReportController(reports);

    /** 伪造当前登录用户；getName() 是 JWT 里的 subject，即用户 id */
    private Authentication loginAs(String userId)
    {
        Authentication a = mock(Authentication.class);
        when(a.getName()).thenReturn(userId);
        return a;
    }

    @Test
    @DisplayName("B7 现状固化：举报【不存在的商品 id】也会生成举报单")
    void 现状_不存在的商品也会落库()
    {
        // 前置：去重查询返回“没有重复”，让流程走到落库
        when(reports.existsByReporterIdAndReportedItemIdAndCreatedAtAfter(anyString(), anyString(), any()))
                .thenReturn(false);

        // 请求体：reportedUserId=null，reportedItemId 是一个绝不存在的随机串
        String ghostItemId = "item-does-not-exist-" + UUID.randomUUID();
        ReportRequest req = new ReportRequest(null, ghostItemId, "虚假信息", "商品描述与实际不符");

        // 执行：不抛异常就说明受理了
        assertDoesNotThrow(() -> controller.create(loginAs("user-1"), req));

        // 证据 1：save 被调用了一次 → 工单真的写库了
        verify(reports, times(1)).save(any(ReportTicket.class));

        // 证据 2：落库的工单指向那个不存在的 id，且状态是待处理
        verify(reports).save(argThat(t ->
                ghostItemId.equals(t.getReportedItemId())
                        && t.getReporterId().equals("user-1")
                        && t.getStatus() == com.campus.trade.domain.ReportStatus.PENDING));
    }

    @Test
    @DisplayName("B7 缺陷断言：举报不存在的商品应当被拒绝（当前会失败 = 证明缺陷）")
    void 缺陷期望_举报不存在的商品应被拒绝()
    {
        when(reports.existsByReporterIdAndReportedItemIdAndCreatedAtAfter(anyString(), anyString(), any()))
                .thenReturn(false);

        ReportRequest req = new ReportRequest(null, "item-not-exist", "虚假信息", "随便写");

        // 按需求（FR-09-01 / SMRP-01-ST-26）：对象不存在 → 拒绝受理，不生成工单
        assertThrows(IllegalArgumentException.class,
                () -> controller.create(loginAs("user-1"), req),
                "缺陷：不存在的商品 id 未被拒绝，举报单仍然被创建");

        verify(reports, never()).save(any(ReportTicket.class));
    }

    @Test
    @DisplayName("B3 缺陷断言：举报不存在的用户应当被拒绝（当前会失败）")
    void 缺陷期望_举报不存在的用户应被拒绝()
    {
        when(reports.existsByReporterIdAndReportedUserIdAndCreatedAtAfter(anyString(), anyString(), any()))
                .thenReturn(false);

        ReportRequest req = new ReportRequest("user-not-exist", null, "骚扰", "私信辱骂");

        assertThrows(IllegalArgumentException.class,
                () -> controller.create(loginAs("user-1"), req));
        verify(reports, never()).save(any(ReportTicket.class));
    }

    @Test
    @DisplayName("B1 回归：两个目标都不填 → 400")
    void 两个目标都不填_拒绝()
    {
        ReportRequest req = new ReportRequest(null, null, "虚假信息", "说明");
        assertThrows(IllegalArgumentException.class, () -> controller.create(loginAs("user-1"), req));
        verify(reports, never()).save(any(ReportTicket.class));
    }

    @Test
    @DisplayName("B5 回归：24 小时内重复举报 → 400")
    void 重复举报_拒绝()
    {
        when(reports.existsByReporterIdAndReportedItemIdAndCreatedAtAfter(anyString(), anyString(), any()))
                .thenReturn(true);

        ReportRequest req = new ReportRequest(null, "item-1", "虚假信息", "说明");
        assertThrows(IllegalArgumentException.class, () -> controller.create(loginAs("user-1"), req));
        verify(reports, never()).save(any(ReportTicket.class));
    }

    @Test
    @DisplayName("B6 阳性对照：对象存在且不重复 → 生成工单")
    void 合法举报_成功()
    {
        when(reports.existsByReporterIdAndReportedItemIdAndCreatedAtAfter(anyString(), anyString(), any()))
                .thenReturn(false);

        ReportRequest req = new ReportRequest(null, "item-1", "虚假信息", "说明");
        assertDoesNotThrow(() -> controller.create(loginAs("user-1"), req));
        verify(reports, times(1)).save(any(ReportTicket.class));
    }
}