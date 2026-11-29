package com.campus.trade.notify;

import com.campus.trade.domain.Item;
import com.campus.trade.domain.OrderTicket;
import com.campus.trade.domain.ReportTicket;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 通知模板与 V2.5 状态转换目录（S5 的通知侧“单一事实来源”）。
 *
 * <p>这里做三件事：</p>
 * <ol>
 *   <li><b>44 条状态转换目录</b>：按 SRS V2.5 §9.4 逐条登记商品 SMI-01（ST-01~13）、订单 SMO-01（ST-14~25）、
 *       举报 SMRP-01（ST-26~35）、账号 SMU-01（ST-36~44），并标注该转换的通知接收方与当前实现状态。
 *       目录被 {@code S5TraceabilityTests} 自动校验，保证“44 条一条不少”且与覆盖矩阵文档一致。</li>
 *   <li><b>站内信文案</b>：所有标题/正文都在服务端生成（<b>不接受前端传入</b>），
 *       文案里不出现学号、真实姓名、联系方式、举报人身份等隐私字段（Q-21、DD-20）。</li>
 *   <li><b>去重键</b>：每条文案同时给出 dedupeKey，保证同一业务事实只产生一条站内信（QA-11）。</li>
 * </ol>
 */
public final class NotificationTemplates
{
    /** 事件类型/模板编码（= event_outbox.event_type = notification.template_code） */
    public static final String ORDER_CREATED = "ORDER_CREATED";
    public static final String ORDER_ACCEPTED = "ORDER_ACCEPTED";
    public static final String ORDER_CANCELLED = "ORDER_CANCELLED";
    public static final String ORDER_COMPLETED = "ORDER_COMPLETED";
    public static final String ORDER_HANDOVER_RECORDED = "ORDER_HANDOVER_RECORDED";
    public static final String ORDER_PAID_DECLARED = "ORDER_PAID_DECLARED";
    public static final String ITEM_SUBMITTED = "ITEM_SUBMITTED";
    public static final String ITEM_APPROVED = "ITEM_APPROVED";
    public static final String ITEM_REJECTED = "ITEM_REJECTED";
    public static final String ITEM_DELISTED = "ITEM_DELISTED";
    public static final String ITEM_FROZEN = "ITEM_FROZEN";
    public static final String ITEM_REVIEW_OVERDUE = "ITEM_REVIEW_OVERDUE";
    /** 举报知情通知：发给被举报人，绝不披露举报人身份（DD-20、D-03） */
    public static final String REPORT_SUBMITTED = "REPORT_SUBMITTED";
    /** 举报核实后认定不构成违规：举报人与被举报人各收到一条（SMRP-01-ST-29） */
    public static final String REPORT_DISMISSED = "REPORT_DISMISSED";
    /** 举报核实违规成立、已按规则处置：通知被处置人（SMRP-01-ST-30） */
    public static final String REPORT_SANCTIONED = "REPORT_SANCTIONED";

    /** 通知实现状态：已接入 S5 事件采集（实时旁路或定时补偿） */
    public static final String WIRED = "已接入";
    /** 通知实现状态：模板与接收方已定，等对应模块（S1/S3/S4）把转换点合并进来即可生效 */
    public static final String PREPARED = "模板已备";
    /** 通知实现状态：SRS 未要求对用户发通知 */
    public static final String NOT_REQUIRED = "无需通知";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private NotificationTemplates()
    {
    }

    /**
     * 一条 V2.5 状态转换的登记项。
     *
     * @param code        转换编号，如 SMO-01-ST-14
     * @param objectName  对象名：商品 / 订单 / 举报单 / 账号
     * @param fromState   当前状态
     * @param toState     目标状态
     * @param eventType   该转换触发的通知事件类型（无需通知时为 null）
     * @param recipient   通知接收方（文字描述，便于评审核对）
     * @param status      当前实现状态（已接入 / 模板已备 / 无需通知）
     */
    public record TransitionSpec(String code, String objectName, String fromState, String toState, String eventType,
                                 String recipient, String status)
    {
    }

    /** V2.5 全部 44 条状态转换（SRS §9.4.1~9.4.4 逐条），顺序与编号一致。 */
    public static final List<TransitionSpec> TRANSITIONS = List.of(
            // 9.4.1 商品 SMI-01，ST-01~ST-13
            new TransitionSpec("SMI-01-ST-01", "商品", "（初始）", "草稿", null, "—", NOT_REQUIRED),
            new TransitionSpec("SMI-01-ST-02", "商品", "草稿", "待审核", ITEM_SUBMITTED, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-03", "商品", "待审核", "已上架", ITEM_APPROVED, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-04", "商品", "待审核", "已驳回", ITEM_REJECTED, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-05", "商品", "已驳回", "待审核", ITEM_SUBMITTED, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-06", "商品", "已上架", "已被预订", ORDER_CREATED, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-07", "商品", "已上架", "已下架", ITEM_DELISTED, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-08", "商品", "已被预订", "已上架", ORDER_CANCELLED, "买卖双方", WIRED),
            new TransitionSpec("SMI-01-ST-09", "商品", "已被预订", "已售出", ORDER_COMPLETED, "买卖双方", WIRED),
            new TransitionSpec("SMI-01-ST-10", "商品", "已下架", "待审核", ITEM_SUBMITTED, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-11", "商品", "已上架", "已冻结", ITEM_FROZEN, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-12", "商品", "已被预订", "已冻结", ITEM_FROZEN, "卖家", WIRED),
            new TransitionSpec("SMI-01-ST-13", "商品", "已冻结", "已上架", null, "买卖双方", PREPARED),
            // 9.4.2 订单 SMO-01，ST-14~ST-25
            new TransitionSpec("SMO-01-ST-14", "订单", "（初始）", "待卖家确认", ORDER_CREATED, "卖家", WIRED),
            new TransitionSpec("SMO-01-ST-15", "订单", "待卖家确认", "待交付", ORDER_ACCEPTED, "买家", WIRED),
            new TransitionSpec("SMO-01-ST-16", "订单", "待卖家确认", "已取消", ORDER_CANCELLED, "买卖双方", WIRED),
            new TransitionSpec("SMO-01-ST-17", "订单", "待卖家确认", "已取消", ORDER_CANCELLED, "买家", WIRED),
            new TransitionSpec("SMO-01-ST-18", "订单", "待卖家确认", "已取消", ORDER_CANCELLED, "买卖双方", WIRED),
            new TransitionSpec("SMO-01-ST-19", "订单", "待交付", "已完成", ORDER_COMPLETED, "买卖双方", WIRED),
            new TransitionSpec("SMO-01-ST-20", "订单", "待交付", "已取消", ORDER_CANCELLED, "买卖双方", WIRED),
            new TransitionSpec("SMO-01-ST-21", "订单", "待交付", "退货中", "RETURN_REQUESTED", "卖家", WIRED),
            new TransitionSpec("SMO-01-ST-22", "订单", "退货中", "已取消", ORDER_CANCELLED, "买卖双方", WIRED),
            new TransitionSpec("SMO-01-ST-23", "订单", "退货中", "纠纷中", "DISPUTE_OPENED", "买卖双方", WIRED),
            new TransitionSpec("SMO-01-ST-24", "订单", "纠纷中", "已完成", ORDER_COMPLETED, "买卖双方", WIRED),
            new TransitionSpec("SMO-01-ST-25", "订单", "纠纷中", "已取消", ORDER_CANCELLED, "买卖双方", WIRED),
            // 9.4.3 举报单 SMRP-01，ST-26~ST-35
            new TransitionSpec("SMRP-01-ST-26", "举报单", "（初始）", "待受理", REPORT_SUBMITTED, "被举报人（不披露举报人）", WIRED),
            new TransitionSpec("SMRP-01-ST-27", "举报单", "待受理", "核实中", null, "举报人", PREPARED),
            new TransitionSpec("SMRP-01-ST-28", "举报单", "待受理", "已驳回", null, "举报人", PREPARED),
            new TransitionSpec("SMRP-01-ST-29", "举报单", "核实中", "已驳回", REPORT_DISMISSED, "双方（各自一条）", WIRED),
            new TransitionSpec("SMRP-01-ST-30", "举报单", "核实中", "已处置", REPORT_SANCTIONED, "被处置人", WIRED),
            new TransitionSpec("SMRP-01-ST-31", "举报单", "已处置", "申诉复核中", null, "管理员", PREPARED),
            new TransitionSpec("SMRP-01-ST-32", "举报单", "申诉复核中", "处置生效", null, "双方", PREPARED),
            new TransitionSpec("SMRP-01-ST-33", "举报单", "申诉复核中", "处置生效", null, "双方", PREPARED),
            new TransitionSpec("SMRP-01-ST-34", "举报单", "已处置", "处置生效", null, "被处置人", PREPARED),
            new TransitionSpec("SMRP-01-ST-35", "举报单", "核实中", "待受理", null, "举报人", PREPARED),
            // 9.4.4 用户账号 SMU-01，ST-36~ST-44
            new TransitionSpec("SMU-01-ST-36", "账号", "（初始）", "未认证", null, "—", NOT_REQUIRED),
            new TransitionSpec("SMU-01-ST-37", "账号", "未认证", "认证审核中", null, "本人", PREPARED),
            new TransitionSpec("SMU-01-ST-38", "账号", "认证审核中", "正常", null, "本人", PREPARED),
            new TransitionSpec("SMU-01-ST-39", "账号", "认证审核中", "未认证", null, "本人", PREPARED),
            new TransitionSpec("SMU-01-ST-40", "账号", "正常", "已限权", null, "被处置人", PREPARED),
            new TransitionSpec("SMU-01-ST-41", "账号", "正常", "已封禁", null, "被处置人", PREPARED),
            new TransitionSpec("SMU-01-ST-42", "账号", "已限权", "正常", null, "本人", PREPARED),
            new TransitionSpec("SMU-01-ST-43", "账号", "已限权", "已封禁", null, "被处置人", PREPARED),
            new TransitionSpec("SMU-01-ST-44", "账号", "已封禁", "正常", null, "本人", PREPARED));

    /** 转换编号 → 登记项，便于按编号查（含重复编号去重后保留首条） */
    private static final Map<String, TransitionSpec> BY_CODE = index();

    private static Map<String, TransitionSpec> index()
    {
        Map<String, TransitionSpec> map = new LinkedHashMap<>();
        for (TransitionSpec spec : TRANSITIONS)
            map.putIfAbsent(spec.code(), spec);
        return Map.copyOf(map);
    }

    /** 按转换编号查询登记项 */
    public static Optional<TransitionSpec> find(String code)
    {
        return Optional.ofNullable(code == null ? null : BY_CODE.get(code));
    }

    /** 按事件类型反查它承接的转换编号（供监控与覆盖矩阵使用） */
    public static List<String> codesOf(String eventType)
    {
        return TRANSITIONS.stream().filter(t -> eventType.equals(t.eventType())).map(TransitionSpec::code).toList();
    }

    // ------------------------------------------------------------------
    // 站内信文案：服务端生成，含去重键
    // ------------------------------------------------------------------

    /** 买家下单成功 → 通知卖家确认（SMO-01-ST-14 / SMI-01-ST-06） */
    public static NotificationDraft orderCreated(OrderTicket order, String itemTitle)
    {
        String title = "您有新的订单待确认";
        String content = "买家已对《" + safe(itemTitle) + "》下单，成交价 " + money(order.getPrice())
                + "，约定交付 " + time(order.getAgreedDeliveryTime()) + "，地点 " + safe(order.getAgreedDeliveryPlace())
                + "。请在 24 小时内确认，超时将自动取消。";
        return new NotificationDraft(NotificationDraft.key(ORDER_CREATED, order.getId(), order.getSellerId(), null),
                ORDER_CREATED, "SMO-01-ST-14", "ORDER", order.getId(), order.getSellerId(), title, content,
                "orderId=" + order.getId() + ";price=" + money(order.getPrice()));
    }

    /** 卖家接受订单 → 通知买家（SMO-01-ST-15） */
    public static NotificationDraft orderAccepted(OrderTicket order, String itemTitle)
    {
        String title = "卖家已确认您的订单";
        String content = "《" + safe(itemTitle) + "》的订单 " + shortId(order.getId())
                + " 已被卖家接受，请按约定时间地点完成线下交付。";
        return new NotificationDraft(NotificationDraft.key(ORDER_ACCEPTED, order.getId(), order.getBuyerId(), null),
                ORDER_ACCEPTED, "SMO-01-ST-15", "ORDER", order.getId(), order.getBuyerId(), title, content,
                "orderId=" + order.getId());
    }

    /** 订单取消 → 通知一方（ST-16 买家取消 / ST-17 卖家拒绝 / ST-18 超时 / ST-20 协商终止） */
    public static NotificationDraft orderCancelled(OrderTicket order, String itemTitle, String recipientId, String reason, String transitionCode)
    {
        String title = "订单已取消";
        String content = "《" + safe(itemTitle) + "》的订单 " + shortId(order.getId()) + " 已取消，原因："
                + safe(reason) + "。商品已重新回到集市，可以再次下单。";
        return new NotificationDraft(NotificationDraft.key(ORDER_CANCELLED, order.getId(), recipientId, null),
                ORDER_CANCELLED, transitionCode, "ORDER", order.getId(), recipientId, title, content,
                "orderId=" + order.getId());
    }

    /** 订单完成 → 通知一方（SMO-01-ST-19 / SMI-01-ST-09） */
    public static NotificationDraft orderCompleted(OrderTicket order, String itemTitle, String recipientId)
    {
        String title = "订单已完成";
        String content = "《" + safe(itemTitle) + "》的订单 " + shortId(order.getId())
                + " 已完成，成交价 " + money(order.getPrice()) + "。可在 7×24 小时内对本次交易进行评价。";
        return new NotificationDraft(NotificationDraft.key(ORDER_COMPLETED, order.getId(), recipientId, null),
                ORDER_COMPLETED, "SMO-01-ST-19", "ORDER", order.getId(), recipientId, title, content,
                "orderId=" + order.getId());
    }

    /** 卖家登记交付（FR-07-01，不改变订单状态） → 通知买家 */
    public static NotificationDraft handoverRecorded(OrderTicket order, String itemTitle, LocalDateTime actualTime, String place)
    {
        String title = "卖家已登记交付";
        String content = "《" + safe(itemTitle) + "》的订单 " + shortId(order.getId()) + " 已登记交付："
                + time(actualTime) + "，地点 " + safe(place) + "。确认无误后请点击「确认收货」。";
        return new NotificationDraft(NotificationDraft.key(ORDER_HANDOVER_RECORDED, order.getId(), order.getBuyerId(), null),
                ORDER_HANDOVER_RECORDED, null, "ORDER", order.getId(), order.getBuyerId(), title, content,
                "orderId=" + order.getId());
    }

    /** 卖家登记线下已收款（FR-06-09） → 通知买家 */
    public static NotificationDraft paidDeclared(OrderTicket order, String itemTitle)
    {
        String title = "卖家已登记线下收款";
        String content = "针对《" + safe(itemTitle) + "》的订单 " + shortId(order.getId())
                + "，卖家已登记线下已收款。本平台不接在线支付，请以实际交付与当面验货为准。";
        return new NotificationDraft(NotificationDraft.key(ORDER_PAID_DECLARED, order.getId(), order.getBuyerId(), null),
                ORDER_PAID_DECLARED, null, "ORDER", order.getId(), order.getBuyerId(), title, content,
                "orderId=" + order.getId());
    }

    /** 卖家提交审核（SMI-01-ST-02 / ST-05） → 通知卖家 */
    public static NotificationDraft itemSubmitted(Item item, String transitionCode)
    {
        String title = "商品已提交审核";
        String content = "《" + safe(item.getTitle()) + "》已提交审核，审核通过后会出现在集市中。审核超过 24 小时未处理会自动提醒审核员。";
        return new NotificationDraft(NotificationDraft.key(ITEM_SUBMITTED, item.getId(), item.getSellerId(), fingerprint(item)),
                ITEM_SUBMITTED, transitionCode, "ITEM", item.getId(), item.getSellerId(), title, content,
                "itemId=" + item.getId());
    }

    /** 审核通过（SMI-01-ST-03） → 通知卖家 */
    public static NotificationDraft itemApproved(Item item)
    {
        String title = "商品审核通过";
        String content = "《" + safe(item.getTitle()) + "》已审核通过并上架，现在可以在集市中被搜索和下单。";
        return new NotificationDraft(NotificationDraft.key(ITEM_APPROVED, item.getId(), item.getSellerId(), fingerprint(item)),
                ITEM_APPROVED, "SMI-01-ST-03", "ITEM", item.getId(), item.getSellerId(), title, content,
                "itemId=" + item.getId());
    }

    /** 审核驳回（SMI-01-ST-04） → 通知卖家，必须带上驳回理由（DD-28） */
    public static NotificationDraft itemRejected(Item item)
    {
        String reason = item.getRejectReason() == null || item.getRejectReason().isBlank() ? "未填写（请向审核员核实）" : item.getRejectReason();
        String title = "商品未通过审核";
        String content = "《" + safe(item.getTitle()) + "》未通过审核，理由：" + safe(reason) + "。修改后可重新提交审核。";
        return new NotificationDraft(NotificationDraft.key(ITEM_REJECTED, item.getId(), item.getSellerId(), fingerprint(item)),
                ITEM_REJECTED, "SMI-01-ST-04", "ITEM", item.getId(), item.getSellerId(), title, content,
                "itemId=" + item.getId());
    }

    /** 卖家下架（SMI-01-ST-07 / ST-10 前序） → 通知卖家 */
    public static NotificationDraft itemDelisted(Item item)
    {
        String title = "商品已下架";
        String content = "《" + safe(item.getTitle()) + "》已下架并退出检索结果。修改后可重新提交审核。";
        return new NotificationDraft(NotificationDraft.key(ITEM_DELISTED, item.getId(), item.getSellerId(), fingerprint(item)),
                ITEM_DELISTED, "SMI-01-ST-07", "ITEM", item.getId(), item.getSellerId(), title, content,
                "itemId=" + item.getId());
    }

    /** 商品被冻结（SMI-01-ST-11 / ST-12、SMRP-01-ST-30） → 通知卖家 */
    public static NotificationDraft itemFrozen(Item item)
    {
        String title = "商品已被冻结";
        String content = "《" + safe(item.getTitle()) + "》因违规处置被冻结并退出检索。处置依据与申诉方式请查看处置通知（不披露举报人信息）。";
        return new NotificationDraft(NotificationDraft.key(ITEM_FROZEN, item.getId(), item.getSellerId(), fingerprint(item)),
                ITEM_FROZEN, "SMI-01-ST-11", "ITEM", item.getId(), item.getSellerId(), title, content,
                "itemId=" + item.getId());
    }

    /** 待审核超时提醒（FR-11-04） → 通知审核员/管理员；按“商品 + 自然日 + 接收人”去重 */
    public static NotificationDraft reviewOverdue(Item item, String recipientId, LocalDateTime now)
    {
        String day = now.format(DateTimeFormatter.ISO_LOCAL_DATE);
        String title = "待审核商品已超过 24 小时";
        String content = "商品《" + safe(item.getTitle()) + "》提交审核已超过 24 小时仍未处理，请尽快在审核工作台处理（不会自动通过）。";
        return new NotificationDraft(NotificationDraft.key(ITEM_REVIEW_OVERDUE, item.getId(), recipientId, day),
                ITEM_REVIEW_OVERDUE, "SMI-01-ST-03", "ITEM", item.getId(), recipientId, title, content,
                "itemId=" + item.getId() + ";day=" + day);
    }

    // ------------------------------------------------------------------
    // 举报通知（SMRP-01-ST-26 / ST-29 / ST-30）
    //
    // 隐私红线（Q-21、DD-20、D-03）：发给被举报人/被处置人的通知里，
    // 不得出现举报人 id、昵称、学号、举报时间等任何可推断举报人身份的线索。
    // 因此这三条模板只使用「被举报对象描述 + 举报类型」，不引用 reporterId 与 createdAt。
    // ------------------------------------------------------------------

    /** 举报已受理 → 通知被举报人（SMRP-01-ST-26）；不披露举报人 */
    public static NotificationDraft reportSubmitted(ReportTicket report, String target, String reportedUserId)
    {
        String title = "你有一条举报正在核实";
        String content = "平台收到一条针对" + target + "的违规举报（类型：" + safe(report.getReportType())
                + "），目前正在核实。核实不成立不会对你造成影响，结论会另行通知。"
                + "按规范，平台不披露举报人信息。";
        return new NotificationDraft(NotificationDraft.key(REPORT_SUBMITTED, report.getId(), reportedUserId, null),
                REPORT_SUBMITTED, "SMRP-01-ST-26", "REPORT", report.getId(), reportedUserId, title, content,
                "reportId=" + report.getId() + ";type=" + report.getReportType());
    }

    /** 核实后认定不构成违规 → 通知被举报人（SMRP-01-ST-29 双方之一） */
    public static NotificationDraft reportDismissedForReported(ReportTicket report, String target, String reportedUserId)
    {
        String title = "关于你的举报已核实：未发现违规";
        String content = "平台对" + target + "的举报（类型：" + safe(report.getReportType())
                + "）核实完毕，未发现违规，相关功能与状态不会受影响。";
        return new NotificationDraft(NotificationDraft.key(REPORT_DISMISSED, report.getId(), reportedUserId, null),
                REPORT_DISMISSED, "SMRP-01-ST-29", "REPORT", report.getId(), reportedUserId, title, content,
                "reportId=" + report.getId());
    }

    /** 核实后认定不构成违规 → 通知举报人（SMRP-01-ST-29 双方之一） */
    public static NotificationDraft reportDismissedForReporter(ReportTicket report, String target, String reporterId)
    {
        String title = "你的举报已核实：未构成违规";
        String content = "你提交的关于" + target + "的举报（类型：" + safe(report.getReportType())
                + "）已核实，事实与证据不足以认定违规，举报单已驳回。感谢你参与校园治理。";
        return new NotificationDraft(NotificationDraft.key(REPORT_DISMISSED, report.getId(), reporterId, null),
                REPORT_DISMISSED, "SMRP-01-ST-29", "REPORT", report.getId(), reporterId, title, content,
                "reportId=" + report.getId());
    }

    /** 违规成立并已处置 → 通知被处置人（SMRP-01-ST-30）；不披露举报人 */
    public static NotificationDraft reportSanctioned(ReportTicket report, String target, String reportedUserId)
    {
        String title = "关于举报的处置结果";
        String content = "平台对" + target + "的举报（类型：" + safe(report.getReportType())
                + "）核实后认定违规成立，已按治理规则执行处置。处置依据、期限与申诉渠道请查看处置通知，"
                + "平台不披露举报人信息。";
        return new NotificationDraft(NotificationDraft.key(REPORT_SANCTIONED, report.getId(), reportedUserId, null),
                REPORT_SANCTIONED, "SMRP-01-ST-30", "REPORT", report.getId(), reportedUserId, title, content,
                "reportId=" + report.getId());
    }

    // ------------------------------------------------------------------
    // 格式化辅助
    // ------------------------------------------------------------------

    /** 状态指纹：同一商品的同一状态每次出现（提交/上架/驳回）都要能区分，避免去重键把后续通知吃掉 */
    public static String fingerprint(Item item)
    {
        return String.valueOf(item.getStatus()) + '|' + item.getPublishedAt() + '|' + item.getListedAt() + '|' + item.getRejectReason();
    }

    static String safe(String value)
    {
        return value == null || value.isBlank() ? "未填写" : value;
    }

    static String time(LocalDateTime value)
    {
        return value == null ? "未约定" : value.format(TIME);
    }

    static String money(BigDecimal value)
    {
        return value == null ? "¥0.00" : "¥" + value.toPlainString();
    }

    static String shortId(String id)
    {
        if (id == null)
            return "—";
        return id.length() <= 8 ? id : id.substring(0, 8);
    }
}
