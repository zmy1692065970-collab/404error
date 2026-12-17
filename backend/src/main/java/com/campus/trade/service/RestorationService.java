package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;

/**
 * 处置执行与恢复。恢复"已上架"严格按架构 11.4 / Q-17 三项同时判定，
 * 不允许回填处置前状态；每次恢复都写 item_restore_log（原处置、时间、执行者、命中分支）。
 */
@Service
public class RestorationService {
    /** 恢复判定结果：最终状态、命中分支与说明。 */
    public record Outcome(String status, String branch, String detail) {}

    private static final List<OrderStatus> ACTIVE_ORDERS =
            List.of(OrderStatus.PENDING_SELLER_CONFIRM, OrderStatus.PENDING_HANDOVER,
                    OrderStatus.RETURNING, OrderStatus.DISPUTED);
    private static final EnumSet<ItemStatus> ACTIVE_LISTING =
            EnumSet.of(ItemStatus.LISTED, ItemStatus.RESERVED);

    private final RestockService restocks;
    private final ItemRepository items;
    private final CategoryRepository categories;
    private final OrderRepository orders;
    private final UserRepository users;
    private final SanctionRepository sanctions;
    private final StateHistory history;
    private final JdbcTemplate db;
    private final int activeLimit;

    public RestorationService(
            RestockService restocks,
            ItemRepository items,
            CategoryRepository categories,
            OrderRepository orders,
            UserRepository users,
            SanctionRepository sanctions,
            StateHistory history,
            JdbcTemplate db,
            @Value("${item.max-active-per-user}") int activeLimit) {
        this.restocks = restocks;
        this.items = items;
        this.categories = categories;
        this.orders = orders;
        this.users = users;
        this.sanctions = sanctions;
        this.history = history;
        this.db = db;
        this.activeLimit = activeLimit;
    }

    /** 处置执行：被举报商品下架冻结，保留原有订单关联。 */
    @Transactional
    public Item freezeItem(String itemId, String actor, String reason) {
        Item item = items.findByIdForUpdate(itemId)
                .orElseThrow(() -> BusinessError.missing("商品不存在"));
        if (ACTIVE_LISTING.contains(item.getStatus())) move(item, ItemStatus.FROZEN, actor, reason);
        return item;
    }

    /** 处置执行：封禁/限权时冻结该账号全部在售与预订商品。 */
    @Transactional
    public void freezeSellerItems(String sellerId, String actor, String reason) {
        for (Item item : items.findBySellerIdOrderByCreatedAtDesc(sellerId)) {
            if (ACTIVE_LISTING.contains(item.getStatus()))
                move(item, ItemStatus.FROZEN, actor, reason);
        }
    }

    /**
     * 恢复单件商品。判定顺序：② 其他未到期处置 → ① 有效占用订单 → ③ 其他上架条件。
     * 任一不满足保持冻结；商品当前不是冻结状态时不做任何改动。
     */
    @Transactional
    public Outcome restoreItem(String itemId, String sanctionId, String actor, String trigger) {
        Item item = items.findByIdForUpdate(itemId)
                .orElseThrow(() -> BusinessError.missing("商品不存在"));
        if (item.getStatus() != ItemStatus.FROZEN)
            return new Outcome(item.getStatus().name(), "UNCHANGED", "商品当前不是冻结状态");

        return evaluate(item, sanctionId, actor, trigger);
    }

    @Transactional
    public Outcome releaseReservation(String itemId, String actor, String trigger) {
        Item item = items.findByIdForUpdate(itemId).orElseThrow();
        if (item.getStatus() != ItemStatus.RESERVED && item.getStatus() != ItemStatus.FROZEN)
            throw BusinessError.conflict("商品已不在预订或冻结状态");
        return evaluate(item, null, actor, trigger);
    }

    private Outcome evaluate(Item item, String sanctionId, String actor, String trigger) {
        String itemId = item.getId();
        String reason = trigger == null ? "恢复判定" : trigger;
        // ② 账号或商品上仍有其他未到期的生效处置：继续冻结。
        if (sanctions.existsActiveAffecting(itemId, item.getSellerId(), SanctionStatus.ACTIVE)) {
            move(item, ItemStatus.FROZEN, actor, reason);
            log(itemId, sanctionId, actor, "KEPT_FROZEN", reason + "：仍有其他未到期处置");
            return new Outcome(ItemStatus.FROZEN.name(), "KEPT_FROZEN", "仍有其他未到期处置");
        }
        // ① 仍有有效占用：只能恢复为已被预订。
        if (orders.existsByItemIdAndStatusIn(itemId, ACTIVE_ORDERS)) {
            move(item, ItemStatus.RESERVED, actor, reason + "：仍有有效订单，恢复为已被预订");
            log(itemId, sanctionId, actor, "RESERVED", reason + "：仍有有效订单");
            return new Outcome(ItemStatus.RESERVED.name(), "RESERVED", "仍有有效订单");
        }
        // ③ 其他上架条件不成立时继续冻结。
        String blocker = listingBlocker(item);
        if (blocker != null) {
            move(item, ItemStatus.FROZEN, actor, reason);
            log(itemId, sanctionId, actor, "KEPT_FROZEN", reason + "：" + blocker);
            return new Outcome(ItemStatus.FROZEN.name(), "KEPT_FROZEN", blocker);
        }
        move(item, ItemStatus.LISTED, actor, reason + "：三项条件成立，恢复已上架");
        log(itemId, sanctionId, actor, "LISTED", reason);
        return new Outcome(ItemStatus.LISTED.name(), "LISTED", "已恢复上架");
    }

    /** 恢复该账号名下全部冻结商品（逐件按 Q-17 判定）。 */
    @Transactional
    public void restoreSellerItems(String sellerId, String sanctionId, String actor, String trigger) {
        for (Item item : items.findBySellerIdOrderByCreatedAtDesc(sellerId)) {
            if (item.getStatus() == ItemStatus.FROZEN)
                restoreItem(item.getId(), sanctionId, actor, trigger);
        }
    }

    /**
     * 按有效处置集合重算账号状态：封禁 > 限权 > 正常。
     * 仅解除由处置派生出的封禁/限权，不覆盖人工设置的其他状态。
     */
    @Transactional
    public void recalculateAccount(String userId, String actor, String trigger) {
        UserAccount account = users.lockAccount(userId)
                .orElseThrow(() -> BusinessError.missing("账号不存在"));
        boolean banned = sanctions.existsByTargetUserIdAndStatusAndType(
                userId, SanctionStatus.ACTIVE, SanctionType.BAN);
        boolean restricted = sanctions.existsByTargetUserIdAndStatusAndType(
                userId, SanctionStatus.ACTIVE, SanctionType.RESTRICT_POSTING);
        AccountStatus current = account.getAccountStatus();
        AccountStatus target = banned
                ? AccountStatus.BANNED
                : restricted ? AccountStatus.RESTRICTED : AccountStatus.ACTIVE;
        if (current == target) return;
        // 没有处置时只允许把处置造成的封禁/限权恢复为正常。
        if (!banned && !restricted && current != AccountStatus.BANNED
                && current != AccountStatus.RESTRICTED) return;
        account.setAccountStatus(target);
        if (current == AccountStatus.BANNED && !banned) {
            db.update("UPDATE order_ticket SET manual_review=false WHERE seller_id=? AND manual_review=true", userId);
        }
        history.record("ACCOUNT", userId, current.name(), target.name(), actor, trigger);
    }

    private String listingBlocker(Item item) {
        if (item.getReturnHoldOrderId() != null) return "等待卖家确认实物已退回";
        UserAccount seller = users.findById(item.getSellerId()).orElse(null);
        if (seller == null) return "卖家账号不存在";
        if (seller.getAccountStatus() != AccountStatus.ACTIVE) return "卖家账号未恢复正常";
        if (seller.getVerificationStatus() != VerificationStatus.VERIFIED) return "卖家未通过认证";
        if (item.getTitle() == null || item.getDescription() == null || item.getPrice() == null
                || item.getItemCondition() == null || item.getDeliveryMethod() == null)
            return "商品资料不完整";
        if (item.getCategoryId() == null
                || categories.findById(item.getCategoryId()).filter(Category::isActive).isEmpty())
            return "商品分类已停用";
        long active =
                items.countBySellerIdAndStatusIn(item.getSellerId(), ACTIVE_LISTING);
        if (active - (ACTIVE_LISTING.contains(item.getStatus()) ? 1 : 0) >= activeLimit) return "卖家在售与预订数量已达上限";
        return null;
    }

    private void move(Item item, ItemStatus next, String actor, String reason) {
        if (item.getStatus() == next) return;
        history.record("ITEM", item.getId(), item.getStatus().name(), next.name(), actor, reason);
        item.setStatus(next);
        if (next == ItemStatus.LISTED) {
            item.setListedAt(LocalDateTime.now());
            restocks.notifyMatches(item);
        }
    }

    private void log(String itemId, String sanctionId, String actor, String branch, String reason) {
        db.update(
                """
                INSERT INTO item_restore_log(item_id, sanction_id, actor_id, branch, reason)
                VALUES (?, ?, ?, ?, ?)
                """,
                itemId,
                sanctionId,
                actor == null ? "SYSTEM" : actor,
                branch,
                reason == null ? null : reason.substring(0, Math.min(reason.length(), 500)));
    }
}
