package com.campus.trade.notify;

import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemStatus;
import com.campus.trade.domain.Role;
import com.campus.trade.domain.UserAccount;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 待审核超时提醒任务（FR-11-04）：商品在“待审核”停留超过 24 小时仍未处理时，
 * 向审核员与管理员发送提醒，并且<b>不得自动通过</b>（SMI-01-ST-03 的失败分支、TR-04）。
 *
 * <p>提醒去重：按「商品 + 自然日 + 接收人」生成去重键，因此同一件商品一天最多提醒一次，
 * 任务重复执行也不会刷屏（§13.2「待审核提醒：提醒去重，不自动审核通过」）。</p>
 *
 * <p>FR-11-05（交付超时 48 小时提醒）在 SRS 中仍是“待确认”，按 §13.2 的约定
 * <b>确认期限前不启用</b>，因此本类不实现，覆盖矩阵中如实标注。</p>
 */
@Component
public class ReviewOverdueReminderJob
{
    /** 任务名（留痕与防重入用） */
    public static final String TASK_NAME = "REVIEW_OVERDUE_REMINDER";

    private final ItemRepository items;
    private final UserRepository users;
    private final OutboxWriter writer;
    private final ScheduledTaskGuard guard;

    /** 开关：部署环境可按需关闭提醒任务 */
    @Value("${campus.notify.review-reminder-enabled:true}")
    private boolean enabled = true;

    /** 待审核超时阈值（小时），SRS FR-11-04 为 24 小时 */
    @Value("${campus.notify.review-overdue-hours:24}")
    private int overdueHours = 24;

    public ReviewOverdueReminderJob(ItemRepository items, UserRepository users, OutboxWriter writer, ScheduledTaskGuard guard)
    {
        this.items = items;
        this.users = users;
        this.writer = writer;
        this.guard = guard;
    }

    /** 定时入口：每 10 分钟扫描一次（与 §13.2 的 10 分钟扫描间隔一致） */
    @Scheduled(fixedDelayString = "${campus.notify.review-reminder-interval-ms:600000}",
            initialDelayString = "${campus.notify.review-reminder-initial-delay-ms:120000}")
    public void remind()
    {
        runReminder(LocalDateTime.now());
    }

    /** 可被管理端/测试直接调用的一次提醒扫描 */
    public ScheduledTaskGuard.TaskOutcome<ReminderReport> runReminder(LocalDateTime reference)
    {
        LocalDateTime at = reference == null ? LocalDateTime.now() : reference;
        return guard.run(TASK_NAME, runKey(at), () -> remindOnce(at));
    }

    /** 扫描一次：对所有超过阈值的待审核商品，向每个审核员/管理员各发一条提醒 */
    public ReminderReport remindOnce(LocalDateTime reference)
    {
        if (!enabled)
            return new ReminderReport(0, 0, 0, false);
        List<UserAccount> staff = users.findAll().stream()
                .filter(user -> user.getRole() == Role.AUDITOR || user.getRole() == Role.ADMIN)
                .toList();
        if (staff.isEmpty())
            return new ReminderReport(0, 0, 0, true);
        List<Item> pending = items.findByStatusOrderByCreatedAtDesc(ItemStatus.PENDING_REVIEW);
        LocalDateTime deadline = reference.minusHours(Math.max(1, overdueHours));
        int overdue = 0;
        int created = 0;
        for (Item item : pending)
        {
            if (item.getPublishedAt() == null || item.getPublishedAt().isAfter(deadline))
                continue;
            overdue++;
            for (UserAccount reviewer : staff)
                if (writer.write(NotificationTemplates.reviewOverdue(item, reviewer.getId(), reference)))
                    created++;
        }
        return new ReminderReport(pending.size(), overdue, created, true);
    }

    /**
     * 一次提醒扫描的结果。
     *
     * @param pendingItems   当前待审核商品数
     * @param overdueItems   其中超过阈值的商品数
     * @param createdEvents  本次新写入的提醒事件数（已提醒过的会被去重）
     * @param enabled        任务开关是否打开
     */
    public record ReminderReport(int pendingItems, int overdueItems, int createdEvents, boolean enabled)
    {
        @Override
        public String toString()
        {
            return enabled
                    ? "待审核 " + pendingItems + " 件，其中超时 " + overdueItems + " 件，新增提醒 " + createdEvents + " 条"
                    : "提醒任务已关闭（campus.notify.review-reminder-enabled=false）";
        }
    }

    /** 工作单元 = 日（同一自然日内重复触发视为同一次执行） */
    static String runKey(LocalDateTime time)
    {
        return "d" + time.format(DateTimeFormatter.ISO_LOCAL_DATE);
    }
}
