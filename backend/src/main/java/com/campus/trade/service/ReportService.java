package com.campus.trade.service;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * S4 举报、处置与申诉闭环。
 *
 * <p>角色分工：审核员领取并核实、提交建议；管理员决定驳回或执行处置；被处置人 7 日内申诉一次；
 * 复核人不得与原处置执行人相同。所有通知都不携带举报人身份，举报时间只按日粗化展示。
 */
@Service
@Transactional
public class ReportService {
    private static final int APPEAL_DAYS = 7;
    private static final int SUPPLEMENT_DAYS = 3;
    private static final int DELIST_DAYS = 7;
    private static final int RESTRICT_DAYS = 30;
    private static final Pattern BASIS = Pattern.compile("(BR|FR)-\\d{2,3}");

    private final ReportRepository reports;
    private final SanctionRepository sanctions;
    private final AppealRepository appeals;
    private final ItemRepository items;
    private final UserRepository users;
    private final StateHistory history;
    private final ReportEvidenceStore evidence;
    private final RestorationService restoration;
    private final GovernanceNotifier notifier;
    private final JdbcTemplate db;

    public ReportService(
            ReportRepository reports,
            SanctionRepository sanctions,
            AppealRepository appeals,
            ItemRepository items,
            UserRepository users,
            StateHistory history,
            ReportEvidenceStore evidence,
            RestorationService restoration,
            GovernanceNotifier notifier,
            JdbcTemplate db) {
        this.reports = reports;
        this.sanctions = sanctions;
        this.appeals = appeals;
        this.items = items;
        this.users = users;
        this.history = history;
        this.evidence = evidence;
        this.restoration = restoration;
        this.notifier = notifier;
        this.db = db;
    }

    // ---------------------------------------------------------------- 举报提交

    /** FR-09-01/02 + BR-11/12：认证且账号正常的学生，24 小时内同一对象只可举报一次。 */
    public ReportSummary create(String reporterId, ReportRequest request) {
        UserAccount reporter =
                users.findById(reporterId).orElseThrow(() -> BusinessError.forbidden("请先登录"));
        if (reporter.getRole() != Role.STUDENT)
            throw BusinessError.forbidden("仅学生账号可提交举报");
        if (reporter.getAccountStatus() != AccountStatus.ACTIVE
                || reporter.getVerificationStatus() != VerificationStatus.VERIFIED)
            throw BusinessError.forbidden("仅已认证且状态正常的学生可举报");

        ReportTarget targetType = parseTarget(request.targetType());
        String targetId = requireText(request.targetId(), 1, 64, "请选择举报对象");
        ReportType reportType = ReportType.parse(request.reportType());
        if (reportType == null) throw BusinessError.input("请选择有效的举报类型");
        String description = requireText(request.description(), 10, 1000, "请填写 10 至 1000 字的事实描述");
        requireTextList(request.evidence());

        String reportedUser;
        String reportedItem = null;
        String targetTitle;
        if (targetType == ReportTarget.ITEM) {
            Item item =
                    items.findById(targetId)
                            .orElseThrow(() -> BusinessError.missing("举报的商品不存在"));
            if (item.getStatus() == ItemStatus.DRAFT) throw BusinessError.missing("举报的商品不存在");
            if (item.getSellerId().equals(reporterId))
                throw BusinessError.rule("不能举报自己发布的商品");
            reportedUser = item.getSellerId();
            reportedItem = item.getId();
            targetTitle = "你发布的商品《" + item.getTitle() + "》";
        } else {
            UserAccount target =
                    users.findById(targetId)
                            .orElseThrow(() -> BusinessError.missing("举报的用户不存在"));
            if (target.getId().equals(reporterId)) throw BusinessError.rule("不能举报自己");
            if (target.getRole() != Role.STUDENT) throw BusinessError.rule("该账号不在可举报范围内");
            reportedUser = target.getId();
            targetTitle = "你的账号";
        }

        if (duplicate(reporterId, targetType, targetId))
            throw BusinessError.rule("同一对象 24 小时内只能举报一次");

        ReportTicket ticket = new ReportTicket();
        ticket.setReporterId(reporterId);
        ticket.setTargetType(targetType);
        ticket.setReportedUserId(reportedUser);
        ticket.setReportedItemId(reportedItem);
        ticket.setReportType(reportType.name());
        ticket.setDescription(description);
        ticket.setStatus(ReportStatus.PENDING);
        ticket.setCreatedAt(LocalDateTime.now());
        reports.saveAndFlush(ticket);
        evidence.attach(ticket.getId(), reporterId, request.evidence());

        history.record("REPORT", ticket.getId(), null, "PENDING", reporterId, "提交举报：" + reportType.label());
        notifier.notify(
                reporterId,
                ticket.getId(),
                "PENDING",
                "举报已提交，平台会在核实后通过站内信通知处理结果。");
        notifier.notify(
                reportedUser,
                ticket.getId(),
                "RECEIVED",
                targetTitle + "被举报（" + reportType.label() + "），平台已受理并开始核实。"
                        + "请留意消息中心，处理结果将在此通知。");
        return summary(ticket);
    }

    public ReportSummary mineOne(String id, String reporterId) {
        ReportTicket ticket =
                reports.findById(id).orElseThrow(() -> BusinessError.missing("举报不存在"));
        if (!ticket.getReporterId().equals(reporterId))
            throw BusinessError.forbidden("无权查看该举报");
        return summary(ticket);
    }

    public List<ReportSummary> mine(String reporterId) {
        return reports.findByReporterIdOrderByCreatedAtDesc(reporterId).stream()
                .map(this::summary)
                .toList();
    }

    // ---------------------------------------------------------------- 领取与核实

    /** FR-09-04 / ST-27：审核员或管理员领取，记录领取人与时间。 */
    public ReportTicket claim(String id, String actor) {
        staff(actor, "仅审核员或管理员可领取举报");
        ReportTicket ticket = lock(id);
        if (ticket.getStatus() != ReportStatus.PENDING)
            throw BusinessError.conflict("该举报当前不可领取");
        if (ticket.getClaimedBy() != null && !ticket.getClaimedBy().equals(actor))
            throw BusinessError.conflict("该举报已由其他人员领取");
        if (ticket.getReportedUserId().equals(actor))
            throw BusinessError.forbidden("不得处理与自己有关的举报");
        ticket.setClaimedBy(actor);
        ticket.setClaimedAt(LocalDateTime.now());
        ticket.setEvidenceDeadline(null);
        move(ticket, ReportStatus.VERIFYING, actor, "领取举报");
        notifier.notify(ticket.getReporterId(), id, "VERIFYING", "你的举报已进入核实阶段。");
        return ticket;
    }

    /** ST-35：证据不足退回待受理，并给出 3 日补充期限。 */
    public ReportTicket requestEvidence(String id, String actor) {
        requireRole(actor, Role.AUDITOR, "仅审核员可要求补充证据");
        ReportTicket ticket = lock(id);
        if (ticket.getStatus() != ReportStatus.VERIFYING || !actor.equals(ticket.getClaimedBy()))
            throw BusinessError.conflict("请先领取该举报");
        ticket.setClaimedBy(null);
        ticket.setClaimedAt(null);
        ticket.setEvidenceDeadline(LocalDateTime.now().plusDays(SUPPLEMENT_DAYS));
        move(ticket, ReportStatus.PENDING, actor, "证据不足，退回补充");
        notifier.notify(
                ticket.getReporterId(),
                id,
                "PENDING",
                "举报证据不足，请在 " + SUPPLEMENT_DAYS + " 日内重新提交补充证据，逾期将驳回。");
        return ticket;
    }

    /** ST-35 补充材料：举报人在期限内重新提交证据，举报回到待受理等待重新领取。 */
    public ReportSummary supplement(String id, String reporterId, List<String> evidenceIds) {
        ReportTicket ticket = lock(id);
        if (!ticket.getReporterId().equals(reporterId))
            throw BusinessError.forbidden("无权补充该举报");
        if (ticket.getStatus() != ReportStatus.PENDING || ticket.getEvidenceDeadline() == null)
            throw BusinessError.conflict("该举报当前不需要补充证据");
        if (ticket.getEvidenceDeadline().isBefore(LocalDateTime.now()))
            throw BusinessError.conflict("补充期限已过，举报将按证据不足驳回");
        requireTextList(evidenceIds);
        evidence.attach(id, reporterId, evidenceIds);
        ticket.setEvidenceDeadline(null);
        move(ticket, ReportStatus.PENDING, reporterId, "举报人补充证据");
        notifier.notify(
                reporterId,
                id,
                "PENDING",
                "补充证据已提交，举报重新进入待受理，工作人员会尽快重新核实。");
        return summary(ticket);
    }

    /** FR-09-06 / 架构 11.6：审核员只提交建议，不能直接执行处置或封禁。 */
    public ReportTicket suggest(String id, String actor, SuggestionRequest request) {
        requireRole(actor, Role.AUDITOR, "仅审核员可提交核实建议");
        ReportTicket ticket = lock(id);
        if (ticket.getStatus() != ReportStatus.VERIFYING || !actor.equals(ticket.getClaimedBy()))
            throw BusinessError.conflict("请先领取该举报");
        String outcome = request.outcome() == null ? "" : request.outcome().strip().toUpperCase(Locale.ROOT);
        String reason = requireText(request.reason(), 1, 1000, "请填写核实说明");
        ticket.setSuggestedBy(actor);
        ticket.setSuggestedAt(LocalDateTime.now());
        ticket.setSuggestedReason(reason);
        if ("DISMISS".equals(outcome)) {
            ticket.setSuggestion("DISMISS");
            ticket.setSuggestedType(null);
            ticket.setSuggestedLevel(null);
            ticket.setSuggestedBasis(null);
        } else if ("SANCTION".equals(outcome)) {
            SanctionType type = SanctionType.parse(request.sanctionType());
            if (type == null) throw BusinessError.input("请选择建议的处置类型");
            if (type == SanctionType.ITEM_DELIST && ticket.getTargetType() != ReportTarget.ITEM)
                throw BusinessError.input("仅商品类举报可建议下架商品");
            ticket.setSuggestion("SANCTION");
            ticket.setSuggestedType(type.name());
            ticket.setSuggestedLevel(type.level());
            ticket.setSuggestedBasis(requireBasis(request.basisItems()));
        } else {
            throw BusinessError.input("请选择核实结论（驳回或不构成违规/建议处置）");
        }
        history.record("REPORT", id, "VERIFYING", "VERIFYING", actor, "提交核实建议：" + outcome);
        return ticket;
    }

    // ---------------------------------------------------------------- 管理员决定

    /** ST-29：管理员驳回举报，须填写理由。 */
    public ReportTicket dismiss(String id, String admin, String reason) {
        requireRole(admin, Role.ADMIN, "仅管理员可驳回举报");
        ReportTicket ticket = lock(id);
        if (ticket.getStatus() != ReportStatus.VERIFYING)
            throw BusinessError.conflict("仅核实中的举报可驳回");
        String text = requireText(reason, 1, 300, "请填写不超过 300 字的驳回理由");
        ticket.setResolution("DISMISSED");
        ticket.setResolutionReason(text);
        ticket.setResolvedBy(admin);
        ticket.setResolvedAt(LocalDateTime.now());
        ticket.setReviewerId(admin);
        ticket.setReviewedAt(LocalDateTime.now());
        move(ticket, ReportStatus.DISMISSED, admin, "驳回：" + text);
        notifier.notify(
                ticket.getReporterId(), id, "DISMISSED", "你的举报经核实不构成违规，已驳回。理由：" + text);
        notifier.notify(
                ticket.getReportedUserId(), id, "DISMISSED", "关于你的举报经核实不构成违规，已驳回。");
        return ticket;
    }

    /** FR-09-06/07 + BR-13：管理员执行处置，强制填写依据条目并留痕。 */
    public ReportTicket decide(String id, String admin, SanctionRequest request) {
        requireRole(admin, Role.ADMIN, "仅管理员可执行处置");
        ReportTicket ticket = lock(id);
        if (ticket.getStatus() != ReportStatus.VERIFYING)
            throw BusinessError.conflict("仅核实中的举报可执行处置");

        SanctionType type = SanctionType.parse(request.type());
        if (type == null) throw BusinessError.input("请选择有效的处置类型");
        if (type == SanctionType.ITEM_DELIST && ticket.getTargetType() != ReportTarget.ITEM)
            throw BusinessError.input("仅商品类举报可下架商品");
        if (type == SanctionType.BAN && !Boolean.TRUE.equals(request.confirm()))
            throw BusinessError.conflict("封禁账号需二次确认");
        String basis = requireBasis(request.basisItems());
        String reason = requireText(request.reason(), 1, 1000, "请填写处置理由");
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime endsAt = endsAt(type, request.endsAt(), now);

        Sanction sanction = new Sanction();
        sanction.setReportId(ticket.getId());
        sanction.setTargetUserId(ticket.getReportedUserId());
        sanction.setTargetItemId(
                type == SanctionType.ITEM_DELIST ? ticket.getReportedItemId() : null);
        sanction.setLevel(type.level());
        sanction.setType(type);
        sanction.setBasisItems(basis);
        sanction.setReason(reason);
        sanction.setExecutorId(admin);
        sanction.setExecutedAt(now);
        sanction.setStartsAt(now);
        sanction.setEndsAt(endsAt);
        sanction.setStatus(SanctionStatus.ACTIVE);
        sanctions.saveAndFlush(sanction);

        applyEffects(ticket, sanction, admin);

        ticket.setResolution("SANCTIONED");
        ticket.setResolutionReason(type.label() + "：" + reason);
        ticket.setResolvedBy(admin);
        ticket.setResolvedAt(now);
        ticket.setReviewerId(admin);
        ticket.setReviewedAt(now);
        move(ticket, ReportStatus.SANCTIONED, admin,
                "执行处置：" + type.label() + "（" + sanction.getId() + "）");
        notifySanction(ticket, sanction);
        notifier.notify(
                ticket.getReporterId(),
                ticket.getId(),
                "SANCTIONED",
                "你的举报已处理：经核实违规成立，平台已对相关对象作出" + type.label() + "处置。");
        return ticket;
    }

    private LocalDateTime endsAt(SanctionType type, LocalDateTime requested, LocalDateTime now) {
        if (requested != null) {
            if (!requested.isAfter(now) || requested.isAfter(now.plusDays(365)))
                throw BusinessError.input("处置期限须晚于当前时间且不超过一年");
            if (type == SanctionType.WARNING)
                throw BusinessError.input("警告处置不需要填写期限");
            return requested;
        }
        return switch (type) {
            case WARNING, BAN -> null;
            case ITEM_DELIST -> now.plusDays(DELIST_DAYS);
            case RESTRICT_POSTING -> now.plusDays(RESTRICT_DAYS);
        };
    }

    private void applyEffects(ReportTicket ticket, Sanction sanction, String admin) {
        String reason = "举报处置：" + sanction.getType().label();
        if (sanction.getType() == SanctionType.ITEM_DELIST
                && sanction.getTargetItemId() != null) {
            restoration.freezeItem(sanction.getTargetItemId(), admin, reason);
        }
        if (sanction.getType() == SanctionType.RESTRICT_POSTING
                || sanction.getType() == SanctionType.BAN) {
            restoration.freezeSellerItems(sanction.getTargetUserId(), admin, reason);
            restoration.recalculateAccount(sanction.getTargetUserId(), admin, reason);
        }
        if (sanction.getType() == SanctionType.BAN) {
            db.update(
                    """
                    UPDATE order_ticket SET remark = ?
                    WHERE seller_id = ? AND status IN ('PENDING_SELLER_CONFIRM', 'PENDING_HANDOVER')
                    """,
                    "待人工处理：卖家账号已封禁",
                    sanction.getTargetUserId());
        }
    }

    private void notifySanction(ReportTicket ticket, Sanction sanction) {
        String deadline = sanction.getEndsAt() == null
                ? "长期"
                : "至 " + sanction.getEndsAt().toLocalDate();
        String target = ticket.getTargetType() == ReportTarget.ITEM
                ? "你发布的商品"
                : "你的账号";
        notifier.notify(
                sanction.getTargetUserId(),
                ticket.getId(),
                "SANCTIONED",
                "处置通知：" + target + "经核实因"
                        + reportTypeLabel(ticket.getReportType())
                        + "违规，平台已执行" + sanction.getType().label() + "，期限" + deadline
                        + "。依据：" + sanction.getBasisItems() + "。处置编号：" + sanction.getId()
                        + "。如有异议，请在处置生效后 7 日内通过“我的处置”提交一次申诉。");
    }

    // ---------------------------------------------------------------- 申诉与复核

    /** FR-09-08 + BR-14：处置生效后 7 日内、同一处置仅一次申诉。 */
    public Appeal appeal(String reportId, String userId, String reason) {
        ReportTicket ticket = lock(reportId);
        if (ticket.getStatus() != ReportStatus.SANCTIONED)
            throw BusinessError.conflict("当前处置不可申诉");
        if (!userId.equals(ticket.getReportedUserId()))
            throw BusinessError.forbidden("仅被处置人可提交申诉");
        Sanction sanction = latestActiveSanction(reportId);
        if (sanction == null) throw BusinessError.conflict("未找到可申诉的处置记录");
        if (LocalDateTime.now().isAfter(sanction.getExecutedAt().plusDays(APPEAL_DAYS)))
            throw BusinessError.conflict("申诉期已过，处置已生效");
        if (appeals.findBySanctionId(sanction.getId()).isPresent())
            throw BusinessError.conflict("同一处置仅可申诉一次");
        String text = requireText(reason, 5, 1000, "请填写 5 至 1000 字的申诉理由");
        Appeal appeal = new Appeal();
        appeal.setReportId(reportId);
        appeal.setSanctionId(sanction.getId());
        appeal.setAppellantId(userId);
        appeal.setReason(text);
        appeal.setStatus(AppealStatus.PENDING);
        appeals.saveAndFlush(appeal);
        move(ticket, ReportStatus.APPEALING, userId, "提交申诉");
        notifier.notify(userId, reportId, "APPEALING", "申诉已提交，等待管理员复核。");
        return appeal;
    }

    /** FR-09-09 / ST-32/33：管理员复核，改判时恢复账号与商品状态，解封需二次确认。 */
    public Appeal reviewAppeal(String appealId, String admin, AppealReviewRequest request) {
        requireRole(admin, Role.ADMIN, "仅管理员可复核申诉");
        if (request.upheld() == null) throw BusinessError.input("请选择维持或改判");
        Appeal appeal =
                appeals.findByIdForUpdate(appealId)
                        .orElseThrow(() -> BusinessError.missing("申诉不存在"));
        if (appeal.getStatus() != AppealStatus.PENDING)
            throw BusinessError.conflict("该申诉已复核");
        Sanction sanction =
                sanctions.findById(appeal.getSanctionId())
                        .orElseThrow(() -> BusinessError.missing("处置记录不存在"));
        if (admin.equals(sanction.getExecutorId()))
            throw BusinessError.forbidden("复核人不得与原处置执行人相同");
        String reason = requireText(request.reason(), 1, 1000, "请填写复核理由");
        ReportTicket ticket = lock(appeal.getReportId());
        if (ticket.getStatus() != ReportStatus.APPEALING)
            throw BusinessError.conflict("举报单不在申诉复核中");
        LocalDateTime now = LocalDateTime.now();
        appeal.setReviewerId(admin);
        appeal.setReviewedAt(now);
        appeal.setDecisionReason(reason);

        if (request.upheld()) {
            appeal.setStatus(AppealStatus.UPHELD);
            ticket.setResolutionReason("维持原处置：" + reason);
            move(ticket, ReportStatus.EFFECTIVE, admin, "维持原处置：" + reason);
            notifier.notify(
                    appeal.getAppellantId(),
                    ticket.getId(),
                    "EFFECTIVE",
                    "申诉复核结果：维持原处置。理由：" + reason);
        } else {
            if (sanction.getType() == SanctionType.BAN && !Boolean.TRUE.equals(request.confirm()))
                throw BusinessError.conflict("解除封禁需二次确认");
            appeal.setStatus(AppealStatus.REVERSED);
            sanction.setStatus(SanctionStatus.LIFTED);
            ticket.setResolutionReason("改判撤销：" + reason);
            move(ticket, ReportStatus.EFFECTIVE, admin, "改判撤销处置：" + reason);
            if (sanction.getType() == SanctionType.RESTRICT_POSTING
                    || sanction.getType() == SanctionType.BAN) {
                restoration.recalculateAccount(
                        sanction.getTargetUserId(), admin, "申诉改判恢复账号");
                restoration.restoreSellerItems(
                        sanction.getTargetUserId(), sanction.getId(), admin, "申诉改判");
            }
            if (sanction.getTargetItemId() != null) {
                restoration.restoreItem(
                        sanction.getTargetItemId(), sanction.getId(), admin, "申诉改判");
            }
            notifier.notify(
                    appeal.getAppellantId(),
                    ticket.getId(),
                    "EFFECTIVE",
                    "申诉复核结果：改判成立，原处置已撤销，相关账号与商品状态已按规则恢复。");
        }
        return appeals.save(appeal);
    }

    public List<SanctionView> mySanctions(String userId) {
        Map<String, String> titles = new HashMap<>();
        return sanctions.findByTargetUserIdOrderByExecutedAtDesc(userId).stream()
                .map(s -> new SanctionView(
                        s.getId(),
                        s.getReportId(),
                        s.getType().name(),
                        s.getType().label(),
                        s.getLevel(),
                        s.getBasisItems(),
                        s.getReason(),
                        s.getStatus().name(),
                        itemTitle(s.getTargetItemId(), titles),
                        s.getExecutedAt(),
                        s.getEndsAt()))
                .toList();
    }

    public List<AppealView> myAppeals(String userId) {
        return appeals.findByAppellantIdOrderByCreatedAtDesc(userId).stream()
                .map(a -> new AppealView(
                        a.getId(),
                        a.getReportId(),
                        a.getStatus().name(),
                        a.getStatus().label(),
                        a.getReason(),
                        a.getDecisionReason(),
                        a.getCreatedAt(),
                        a.getReviewedAt()))
                .toList();
    }

    // ---------------------------------------------------------------- 管理端查询

    public List<ReportTicket> search(
            String status,
            String targetType,
            String reporterId,
            String reportedUserId,
            LocalDateTime from,
            LocalDateTime to) {
        ReportStatus parsedStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                parsedStatus = ReportStatus.valueOf(status.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw BusinessError.input("举报状态筛选值无效");
            }
        }
        ReportTarget parsedTarget = targetType == null || targetType.isBlank()
                ? null
                : parseTarget(targetType);
        final ReportStatus statusFilter = parsedStatus;
        final LocalDateTime fromFilter = from;
        final LocalDateTime toFilter = to;
        String reporter = blankToNull(reporterId);
        String reported = blankToNull(reportedUserId);
        // PostgreSQL 无法为只出现在 "? is null" 里的空参数推断类型（42P18），
        // 因此按实际筛选条件动态拼 SQL，不让空参数进入语句。
        Specification<ReportTicket> spec = (root, query, cb) -> {
            List<Predicate> conditions = new ArrayList<>();
            if (statusFilter != null) conditions.add(cb.equal(root.get("status"), statusFilter));
            if (parsedTarget != null) conditions.add(cb.equal(root.get("targetType"), parsedTarget));
            if (reporter != null) conditions.add(cb.equal(root.get("reporterId"), reporter));
            if (reported != null) conditions.add(cb.equal(root.get("reportedUserId"), reported));
            if (fromFilter != null)
                conditions.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromFilter));
            if (toFilter != null)
                conditions.add(cb.lessThanOrEqualTo(root.get("createdAt"), toFilter));
            if (query != null) {
                query.orderBy(cb.desc(root.get("createdAt")), cb.desc(root.get("id")));
            }
            return cb.and(conditions.toArray(new Predicate[0]));
        };
        return reports.findAll(spec);
    }

    public Map<String, Object> staffDetail(String id, String actor) {
        staff(actor, "仅审核员或管理员可查看举报详情");
        ReportTicket ticket =
                reports.findById(id).orElseThrow(() -> BusinessError.missing("举报不存在"));
        List<Sanction> records = sanctions.findByReportIdOrderByExecutedAtDesc(id);
        Appeal appeal = appeals.findByReportId(id).orElse(null);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("report", ticket);
        detail.put("sanctions", records);
        detail.put("appeal", appeal);
        detail.put("evidenceViews", evidence.viewCount(id));
        return detail;
    }

    public List<ReportEvidenceStore.Link> evidenceLinks(String id, String actor) {
        staff(actor, "仅审核员或管理员可查看举报证据");
        if (!reports.existsById(id)) throw BusinessError.missing("举报不存在");
        return evidence.links(id, actor, true);
    }

    public List<Sanction> sanctions(String status, String type, String userId) {
        SanctionStatus parsedStatus = parseEnum(SanctionStatus.class, status, "处置状态筛选值无效");
        SanctionType parsedType = SanctionType.parse(type);
        if (type != null && !type.isBlank() && parsedType == null)
            throw BusinessError.input("处置类型筛选值无效");
        String filter = blankToNull(userId);
        Specification<Sanction> spec = (root, query, cb) -> {
            List<Predicate> conditions = new ArrayList<>();
            if (parsedStatus != null) conditions.add(cb.equal(root.get("status"), parsedStatus));
            if (parsedType != null) conditions.add(cb.equal(root.get("type"), parsedType));
            if (filter != null) conditions.add(cb.equal(root.get("targetUserId"), filter));
            if (query != null) {
                query.orderBy(cb.desc(root.get("executedAt")), cb.desc(root.get("id")));
            }
            return cb.and(conditions.toArray(new Predicate[0]));
        };
        return sanctions.findAll(spec);
    }

    public List<Appeal> appeals(String status) {
        AppealStatus parsed = parseEnum(AppealStatus.class, status, "申诉状态筛选值无效");
        return parsed == null
                ? appeals.findAll(org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "createdAt"))
                : appeals.findByStatusOrderByCreatedAtDesc(parsed);
    }

    public Map<String, Object> statistics() {
        Map<String, Object> reportCounts = new LinkedHashMap<>();
        reportCounts.put("total", reports.count());
        for (ReportStatus status : ReportStatus.values())
            reportCounts.put(status.name(), reports.countByStatus(status));

        Map<String, Object> sanctionCounts = new LinkedHashMap<>();
        sanctionCounts.put("total", sanctions.count());
        for (SanctionType type : SanctionType.values())
            sanctionCounts.put(type.name(), sanctions.countByType(type));
        for (SanctionStatus status : SanctionStatus.values())
            sanctionCounts.put("status_" + status.name(), sanctions.countByStatus(status));

        Map<String, Object> appealCounts = new LinkedHashMap<>();
        appealCounts.put("total", appeals.count());
        for (AppealStatus status : AppealStatus.values())
            appealCounts.put(status.name(), appeals.countByStatus(status));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reports", reportCounts);
        result.put("sanctions", sanctionCounts);
        result.put("appeals", appealCounts);
        return result;
    }

    public String statisticsCsv() {
        Map<String, Object> stats = statistics();
        StringBuilder csv = new StringBuilder("指标,数值\n");
        appendCsv(csv, "举报", stats.get("reports"));
        appendCsv(csv, "处置", stats.get("sanctions"));
        appendCsv(csv, "申诉", stats.get("appeals"));
        return csv.toString();
    }

    @SuppressWarnings("unchecked")
    private void appendCsv(StringBuilder csv, String prefix, Object values) {
        for (Map.Entry<String, Object> entry : ((Map<String, Object>) values).entrySet())
            csv.append(prefix).append('-').append(entry.getKey()).append(',')
                    .append(entry.getValue()).append('\n');
    }

    // ---------------------------------------------------------------- 定时扫描

    /** ST-34：申诉期届满且未申诉的处置单转为生效。 */
    @Transactional
    public void closeAppealWindows() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(APPEAL_DAYS);
        for (ReportTicket ticket : reports.findByStatusAndResolvedAtBefore(
                ReportStatus.SANCTIONED, cutoff)) {
            if (appeals.findByReportId(ticket.getId()).isPresent()) continue;
            move(ticket, ReportStatus.EFFECTIVE, "SYSTEM", "申诉期届满，处置生效");
            sanctions.findByReportIdOrderByExecutedAtDesc(ticket.getId()).stream()
                    .filter(s -> s.getStatus() == SanctionStatus.ACTIVE)
                    .findFirst()
                    .ifPresent(s -> notifier.notify(
                            s.getTargetUserId(),
                            ticket.getId(),
                            "EFFECTIVE",
                            "申诉期已届满，处置已生效。处置编号：" + s.getId()));
        }
    }

    /** 期限届满的处置自动解除，并按 Q-17 重新计算商品与账号状态。 */
    @Transactional
    public void expireSanctions() {
        LocalDateTime now = LocalDateTime.now();
        for (Sanction sanction : sanctions.findByStatusAndEndsAtBefore(
                SanctionStatus.ACTIVE, now)) {
            sanction.setStatus(SanctionStatus.EXPIRED);
            if (sanction.getTargetItemId() != null) {
                restoration.restoreItem(
                        sanction.getTargetItemId(), sanction.getId(), "SYSTEM", "处置期满");
            }
            if (sanction.getType() == SanctionType.RESTRICT_POSTING
                    || sanction.getType() == SanctionType.BAN) {
                restoration.recalculateAccount(
                        sanction.getTargetUserId(), "SYSTEM", "处置期满恢复账号");
                restoration.restoreSellerItems(
                        sanction.getTargetUserId(), sanction.getId(), "SYSTEM", "处置期满");
            }
            notifier.notify(
                    sanction.getTargetUserId(),
                    sanction.getReportId(),
                    "EXPIRED",
                    "处置已期满，平台已重新计算你的账号与商品状态。处置编号：" + sanction.getId());
        }
    }

    /** ST-28：证据不足且逾期未补充的举报驳回。 */
    @Transactional
    public void dismissUnsupplemented() {
        for (ReportTicket ticket : reports.findByStatusAndEvidenceDeadlineBefore(
                ReportStatus.PENDING, LocalDateTime.now())) {
            ticket.setResolution("DISMISSED");
            ticket.setResolutionReason("证据不足且未在期限内补充");
            ticket.setResolvedBy("SYSTEM");
            ticket.setResolvedAt(LocalDateTime.now());
            move(ticket, ReportStatus.DISMISSED, "SYSTEM", "证据不足逾期未补充");
            notifier.notify(
                    ticket.getReporterId(),
                    ticket.getId(),
                    "DISMISSED",
                    "因证据不足且未在期限内补充，举报已驳回。");
            notifier.notify(
                    ticket.getReportedUserId(),
                    ticket.getId(),
                    "DISMISSED",
                    "关于你的举报因证据不足已驳回。");
        }
    }

    // ---------------------------------------------------------------- 内部工具

    private boolean duplicate(String reporterId, ReportTarget type, String targetId) {
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        return reports.findByReporterIdAndCreatedAtAfter(reporterId, since).stream()
                .anyMatch(r -> type == ReportTarget.ITEM
                        ? targetId.equals(r.getReportedItemId())
                        : r.getReportedItemId() == null && targetId.equals(r.getReportedUserId()));
    }

    private Sanction latestActiveSanction(String reportId) {
        return sanctions.findByReportIdOrderByExecutedAtDesc(reportId).stream()
                .filter(s -> s.getStatus() == SanctionStatus.ACTIVE)
                .findFirst()
                .orElse(null);
    }

    private ReportTicket lock(String id) {
        return reports.findByIdForUpdate(id)
                .orElseThrow(() -> BusinessError.missing("举报不存在"));
    }

    private void move(ReportTicket ticket, ReportStatus next, String actor, String reason) {
        ReportStatus previous = ticket.getStatus();
        ticket.setStatus(next);
        history.record("REPORT", ticket.getId(), previous.name(), next.name(), actor, reason);
    }

    private UserAccount staff(String actor, String message) {
        UserAccount account =
                users.findById(actor).orElseThrow(() -> BusinessError.forbidden("请先登录"));
        if (account.getAccountStatus() != AccountStatus.ACTIVE
                || (account.getRole() != Role.ADMIN && account.getRole() != Role.AUDITOR))
            throw BusinessError.forbidden(message);
        return account;
    }

    private UserAccount requireRole(String actor, Role role, String message) {
        UserAccount account =
                users.findById(actor).orElseThrow(() -> BusinessError.forbidden("请先登录"));
        if (account.getAccountStatus() != AccountStatus.ACTIVE || account.getRole() != role)
            throw BusinessError.forbidden(message);
        return account;
    }

    private static ReportTarget parseTarget(String value) {
        if (value == null || value.isBlank()) throw BusinessError.input("请选择举报对象类型");
        try {
            return ReportTarget.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw BusinessError.input("举报对象类型无效");
        }
    }

    private static String requireText(String value, int min, int max, String message) {
        String text = value == null ? "" : value.strip();
        if (text.length() < min || text.length() > max) throw BusinessError.input(message);
        return text;
    }

    private static void requireTextList(List<String> values) {
        if (values == null || values.isEmpty() || values.size() > 3)
            throw BusinessError.input("请上传 1 至 3 张举报证据");
    }

    private static String requireBasis(String value) {
        String basis = requireText(value, 1, 500, "请填写处置依据条目（如 BR-13、FR-09-06）");
        if (!BASIS.matcher(basis).find())
            throw BusinessError.input("处置依据须引用 BR 或 FR 编号");
        return basis;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String message) {
        if (value == null || value.isBlank()) return null;
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw BusinessError.input(message);
        }
    }

    private String itemTitle(String itemId, Map<String, String> cache) {
        if (itemId == null) return null;
        return cache.computeIfAbsent(
                itemId,
                key -> items.findById(key).map(Item::getTitle).orElse(null));
    }

    private ReportSummary summary(ReportTicket ticket) {
        String targetId = ticket.getTargetType() == ReportTarget.ITEM
                ? ticket.getReportedItemId()
                : ticket.getReportedUserId();
        return new ReportSummary(
                ticket.getId(),
                ticket.getTargetType() == null ? null : ticket.getTargetType().name(),
                targetId,
                ticket.getReportType(),
                reportTypeLabel(ticket.getReportType()),
                ticket.getStatus().name(),
                ticket.getStatus().label(),
                ticket.getDescription(),
                ticket.getResolutionReason(),
                ticket.getEvidenceDeadline(),
                ticket.getCreatedAt(),
                ticket.getResolvedAt());
    }

    private static String reportTypeLabel(String value) {
        ReportType type = ReportType.parse(value);
        return type == null ? value : type.label();
    }
}
