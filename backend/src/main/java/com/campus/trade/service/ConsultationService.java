package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.AccountStatus;
import com.campus.trade.domain.Role;
import com.campus.trade.domain.VerificationStatus;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.OrderStatus;
import com.campus.trade.repo.UserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ConsultationService {
    public record Summary(String id, String itemId, String itemTitle, String peerNickname,
                          LocalDateTime updatedAt, long unreadCount, String lastMessage) {}
    public record Message(String id, String senderId, String content, LocalDateTime createdAt) {}

    private static final String SUMMARIES = """
            SELECT c.id, c.item_id, c.item_title, peer.nickname, c.updated_at,
              (SELECT count(*) FROM consultation_message m WHERE m.consultation_id=c.id
               AND m.sender_id=peer.id AND NOT m.recipient_read) AS unread_count,
              (SELECT m.content FROM consultation_message m WHERE m.consultation_id=c.id
               ORDER BY m.id DESC LIMIT 1) AS last_message
            FROM consultation c JOIN user_account peer
              ON peer.id = CASE WHEN c.buyer_id = ? THEN c.seller_id ELSE c.buyer_id END
            """;
    private static final RowMapper<Summary> SUMMARY = (row, index) -> new Summary(
            row.getString("id"), row.getString("item_id"), row.getString("item_title"),
            row.getString("nickname"), row.getObject("updated_at", LocalDateTime.class),
            row.getLong("unread_count"), row.getString("last_message"));

    private final OrderRepository orders;
    private final ItemRepository items;
    private final UserRepository users;
    private final JdbcTemplate db;
    private final SimpleJdbcInsert insertMessage;

    public ConsultationService(ItemRepository items, UserRepository users, JdbcTemplate db, OrderRepository orders) {
        this.orders = orders;
        this.items = items;
        this.users = users;
        this.db = db;
        this.insertMessage = new SimpleJdbcInsert(db).withTableName("consultation_message")
                .usingColumns("consultation_id", "sender_id", "content", "created_at")
                .usingGeneratedKeyColumns("id");
    }

    @Transactional
    public Summary open(String buyer, String itemId) {
        // 锁定商品直至提交，同一买家并发发起时会复用先前创建的咨询。
        var item = ItemVisibility.requireListed(items.findByIdForUpdate(itemId).orElse(null));
        if (buyer.equals(item.getSellerId())) throw BusinessError.rule("不能咨询自己发布的商品");
        var seller = users.findAccessById(item.getSellerId()).orElseThrow();
        if (seller.getRole() != Role.STUDENT || seller.getAccountStatus() != AccountStatus.ACTIVE
                || seller.getVerificationStatus() != VerificationStatus.VERIFIED) {
            throw BusinessError.forbidden("卖家当前无法接受咨询");
        }
        return findOrCreate(buyer, item, buyer);
    }

    @Transactional
    public Summary openForTermination(String actor, String orderId) {
        String itemId = orders.itemIdOf(orderId).orElseThrow(() -> BusinessError.missing("订单不存在"));
        var item = items.findByIdForUpdate(itemId).orElseThrow();
        var order = orders.lockOrder(orderId).orElseThrow();
        if (!actor.equals(order.getBuyerId()) && !actor.equals(order.getSellerId()))
            throw BusinessError.forbidden("仅交易双方可参与协商");
        if (order.getStatus() != OrderStatus.PENDING_HANDOVER || order.getTerminationRequester() == null)
            throw BusinessError.conflict("当前订单没有待处理的取消申请");
        return findOrCreate(order.getBuyerId(), item, actor);
    }

    private Summary findOrCreate(String buyer, Item item, String actor) {
        String itemId = item.getId();
        var existing = db.query(SUMMARIES + "WHERE c.item_id = ? AND c.buyer_id = ?",
                SUMMARY, actor, itemId, buyer);
        if (!existing.isEmpty()) return existing.get(0);

        var id = UUID.randomUUID().toString();
        db.update("""
                INSERT INTO consultation(id, item_id, item_title, buyer_id, seller_id, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, itemId, item.getTitle(), buyer, item.getSellerId(), LocalDateTime.now());
        return db.queryForObject(SUMMARIES + "WHERE c.id = ?", SUMMARY, actor, id);
    }

    public List<Summary> list(String user) {
        return db.query(SUMMARIES + """
                WHERE c.buyer_id = ? OR c.seller_id = ?
                ORDER BY c.updated_at DESC, c.id DESC
                """, SUMMARY, user, user, user);
    }

    private static final String PARTICIPANT = "SELECT id FROM consultation WHERE id = ? AND (buyer_id = ? OR seller_id = ?)";

    @Transactional(readOnly = true)
    public List<Message> messages(String user, String id) {
        if (db.queryForList(PARTICIPANT, String.class, id, user, user).isEmpty()) {
            throw BusinessError.missing("咨询不存在或不可见");
        }
        return db.query("""
                SELECT id, sender_id, content, created_at FROM consultation_message
                WHERE consultation_id = ? ORDER BY id
                """, (row, index) -> new Message(row.getString("id"), row.getString("sender_id"),
                row.getString("content"), row.getObject("created_at", LocalDateTime.class)), id);
    }

    @Transactional
    public void markRead(String user, String id, long through) {
        if (db.queryForList(PARTICIPANT, String.class, id, user, user).isEmpty())
            throw BusinessError.missing("咨询不存在或不可见");
        db.update("UPDATE consultation_message SET recipient_read=true WHERE consultation_id=? AND sender_id<>? AND id<=? AND NOT recipient_read",
                id, user, through);
    }

    @Transactional
    public Message send(String user, String id, String content) {
        if (db.queryForList(PARTICIPANT + " FOR UPDATE", String.class, id, user, user).isEmpty()) {
            throw BusinessError.missing("咨询不存在或不可见");
        }
        var now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        String body = content.strip();
        Number messageId = insertMessage.executeAndReturnKey(Map.of(
                "consultation_id", id, "sender_id", user, "content", body, "created_at", now));
        db.update("UPDATE consultation SET updated_at = ? WHERE id = ?", now, id);
        return new Message(messageId.toString(), user, body, now);
    }
}
