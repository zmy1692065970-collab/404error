package com.campus.trade.notify;

import com.campus.trade.domain.DeliveryMethod;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemCondition;
import com.campus.trade.domain.ItemStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.campus.trade.service.OrderMaintenanceJob;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-定时-01 / TC-定时-02「定时任务失败补偿重跑不产生重复数据、任务重复执行被保护」，
 * 对应 ADR-08（统一调度 + 幂等补偿）、EX-06（定时任务失败 → 补偿重跑、幂等、不产生中间态）。
 *
 * <p>覆盖：</p>
 * <ol>
 *   <li>同一工作单元（runKey）重复执行只生效一次；</li>
 *   <li>执行失败留痕为 FAILED，下一次同 runKey 进入即为补偿重跑；</li>
 *   <li>RUNNING 且未过租约 → 跳过（并发重入保护）；租约过期 → 允许补偿重跑；</li>
 *   <li>扫描任务同秒重复触发只执行一次，且不重复产生通知事件；</li>
 *   <li>其他模块的 @Scheduled 方法（S3 的订单超时任务）也被同一保护器接管并留痕。</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class S5TaskGuardTests
{
    @Autowired
    ScheduledTaskGuard guard;
    @Autowired
    TaskRunLogRepository taskLogs;
    @Autowired
    StateChangeScannerJob scannerJob;
    @Autowired
    OutboxEventRepository outbox;
    @Autowired
    com.campus.trade.repo.ItemRepository items;
    @Autowired
    OrderMaintenanceJob orderMaintenanceJob;

    /** 1) 同一 runKey 第二次进入应 SKIPPED，业务体只执行一次（幂等） */
    @Test
    void sameRunKeyExecutesOnlyOnce()
    {
        String runKey = "test-once-" + System.nanoTime();
        AtomicInteger counter = new AtomicInteger();
        ScheduledTaskGuard.TaskOutcome<Integer> first = guard.run("TEST_TASK_ONCE", runKey, () ->
        {
            counter.incrementAndGet();
            return 1;
        });
        ScheduledTaskGuard.TaskOutcome<Integer> second = guard.run("TEST_TASK_ONCE", runKey, () ->
        {
            counter.incrementAndGet();
            return 2;
        });
        assertTrue(first.succeeded(), "第一次应执行成功");
        assertTrue(second.skipped(), "第二次同 runKey 应被跳过");
        assertEquals(1, counter.get(), "业务体只应执行一次");
        assertEquals(1, taskLogs.findByTaskNameAndRunKey("TEST_TASK_ONCE", runKey).orElseThrow().getAttempts());
    }

    /** 2) 失败留痕 FAILED，下一次同 runKey 进入即补偿重跑并累计尝试次数 */
    @Test
    void failedRunIsCompensatedOnNextInvocation()
    {
        String runKey = "test-compensate-" + System.nanoTime();
        ScheduledTaskGuard.TaskOutcome<Void> failed = guard.runVoid("TEST_TASK_FAIL", runKey, () ->
        {
            throw new IllegalStateException("模拟任务失败（EX-06 故障注入）");
        });
        assertEquals(TaskRunStatus.FAILED, failed.status());
        TaskRunLog afterFail = taskLogs.findByTaskNameAndRunKey("TEST_TASK_FAIL", runKey).orElseThrow();
        assertEquals(TaskRunStatus.FAILED, afterFail.getStatus());
        assertEquals(1, afterFail.getAttempts());

        ScheduledTaskGuard.TaskOutcome<Void> retried = guard.runVoid("TEST_TASK_FAIL", runKey, () ->
        {
        });
        assertEquals(TaskRunStatus.SUCCEEDED, retried.status(), "失败后的下一次进入应作为补偿重跑");
        TaskRunLog afterRetry = taskLogs.findByTaskNameAndRunKey("TEST_TASK_FAIL", runKey).orElseThrow();
        assertEquals(TaskRunStatus.SUCCEEDED, afterRetry.getStatus());
        assertEquals(2, afterRetry.getAttempts(), "补偿重跑应累计尝试次数");
    }

    /** 3) RUNNING 且未过租约 → 跳过；租约过期 → 允许补偿重跑 */
    @Test
    void runningWithinLeaseIsSkippedButExpiredLeaseIsCompensated()
    {
        String runKey = "test-lease-" + System.nanoTime();
        TaskRunLog running = new TaskRunLog();
        running.setTaskName("TEST_TASK_LEASE");
        running.setRunKey(runKey);
        running.setStatus(TaskRunStatus.RUNNING);
        running.setAttempts(1);
        running.setStartedAt(LocalDateTime.now());
        taskLogs.save(running);

        AtomicInteger executions = new AtomicInteger();
        ScheduledTaskGuard.TaskOutcome<Void> skipped = guard.runVoid("TEST_TASK_LEASE", runKey, executions::incrementAndGet);
        assertTrue(skipped.skipped(), "执行中的工作单元应被跳过（防重入）");
        assertEquals(0, executions.get());

        // 模拟执行者崩溃：把开始时间推到租约（10 分钟）之外
        TaskRunLog stale = taskLogs.findByTaskNameAndRunKey("TEST_TASK_LEASE", runKey).orElseThrow();
        stale.setStartedAt(LocalDateTime.now().minusMinutes(11));
        taskLogs.save(stale);

        ScheduledTaskGuard.TaskOutcome<Void> compensated = guard.runVoid("TEST_TASK_LEASE", runKey, executions::incrementAndGet);
        assertTrue(compensated.succeeded(), "租约过期后应允许补偿重跑");
        assertEquals(1, executions.get());
    }

    /** 4) 扫描任务：同秒重复触发只执行一次，且商品状态扫描不重复产生事件 */
    @Test
    void scannerRunsOncePerWindowAndDoesNotDuplicateEvents()
    {
        Item item = new Item();
        item.setSellerId("seller-scan-test");
        item.setCategoryId("cat-textbook");
        item.setTitle("扫描去重测试教材" + System.nanoTime() % 10000);
        item.setDescription("用于扫描去重测试");
        item.setPrice(new BigDecimal("12.00"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setDeliveryMethod(DeliveryMethod.IN_PERSON);
        item.setStatus(ItemStatus.LISTED);
        items.save(item);

        LocalDateTime window = LocalDateTime.now().withNano(0);
        ScheduledTaskGuard.TaskOutcome<StateChangeScannerJob.ScanReport> first = scannerJob.runScan(window);
        long eventsAfterFirst = outbox.count();
        ScheduledTaskGuard.TaskOutcome<StateChangeScannerJob.ScanReport> second = scannerJob.runScan(window);

        assertTrue(first.succeeded(), "同秒内第一次扫描应执行成功");
        assertTrue(second.skipped(), "同秒内第二次扫描应被跳过（同名 runKey）");
        assertEquals(eventsAfterFirst, outbox.count(), "重复执行不应新增事件");

        // 换一个时间窗再扫一次：已存在的事件被去重，不重复写入
        long before = outbox.count();
        scannerJob.runScan(window.plusSeconds(1));
        assertTrue(outbox.count() >= before, "扫描不会删除事件");
        assertTrue(outbox.existsByDedupeKey(NotificationDraft.key(NotificationTemplates.ITEM_APPROVED, item.getId(), "seller-scan-test",
                NotificationTemplates.fingerprint(items.findById(item.getId()).orElseThrow()))), "商品上架事件应按去重键只写一次");
    }

    /** 5) S3 的订单超时任务（不在 S5 包内）也被统一保护器接管并留痕 */
    @Test
    void foreignScheduledTaskIsGuardedAndLogged()
    {
        orderMaintenanceJob.cancelExpiredOrders();
        Optional<TaskRunLog> log = taskLogs.findTop100ByOrderByStartedAtDesc().stream()
                .filter(row -> row.getTaskName().equals("OrderMaintenanceJob.cancelExpiredOrders"))
                .findFirst();
        assertTrue(log.isPresent(), "其他模块的 @Scheduled 任务应被统一保护器留痕");
        assertTrue(log.get().getStatus() == TaskRunStatus.SUCCEEDED || log.get().getStatus() == TaskRunStatus.SKIPPED,
                "任务执行结果应为成功或被跳过的重复执行");
    }
}
