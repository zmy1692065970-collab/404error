package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemStatus;
import com.campus.trade.notify.OutboxWriter;
import com.campus.trade.repo.ItemRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class PriceOffers {
    public record Offer(String id, String buyerId, String nickname, BigDecimal amount, String status) {}
    public record Pending(String itemId, String itemTitle, BigDecimal amount) {}
    private final JdbcTemplate db;
    private final ItemRepository items;
    private final OutboxWriter notices;
    private final BigDecimal minimum;
    private final BigDecimal maximum;

    public PriceOffers(JdbcTemplate db, ItemRepository items, OutboxWriter notices,
                       @org.springframework.beans.factory.annotation.Value("${item.price-min}") BigDecimal minimum,
                       @org.springframework.beans.factory.annotation.Value("${item.price-max}") BigDecimal maximum) {
        this.db = db;
        this.items = items;
        this.notices = notices;
        this.minimum = minimum;
        this.maximum = maximum;
    }

    private Item listed(String id) {
        var item = items.findByIdForUpdate(id).orElseThrow(() -> BusinessError.missing("商品不存在"));
        if (item.getStatus() != ItemStatus.LISTED) throw BusinessError.conflict("商品当前不可议价");
        return item;
    }

    // 浏览详情也会修改乐观锁版本。只有商品状态流转才开启新的议价周期。
    private long revision(String id) {
        return db.queryForObject("SELECT COALESCE(MAX(id),0) FROM state_transition_log WHERE entity_type='ITEM' AND entity_id=?", Long.class, id);
    }

    public List<Pending> pending(String seller) {
        return db.query("""
                SELECT i.id,i.title,o.amount FROM item_price_offer o JOIN item i ON i.id=o.item_id
                WHERE i.seller_id=? AND i.status='LISTED' AND o.status='PENDING'
                AND o.listing_revision=(SELECT COALESCE(MAX(t.id),0) FROM state_transition_log t
                                        WHERE t.entity_type='ITEM' AND t.entity_id=i.id)
                ORDER BY o.created_at,o.id
                """, (r,n) -> new Pending(r.getString(1),r.getString(2),r.getBigDecimal(3)), seller);
    }

    public List<Offer> list(String id, String actor) {
        Item item = listed(id);
        boolean seller = item.getSellerId().equals(actor);
        String sql = """
                SELECT o.id,o.buyer_id,u.nickname,o.amount,o.status FROM item_price_offer o
                JOIN user_account u ON u.id=o.buyer_id WHERE o.item_id=? AND o.listing_revision=?
                """ + (seller ? "" : " AND o.buyer_id=?") + " ORDER BY o.created_at DESC, o.id";
        long rev = revision(id);
        return db.query(sql, (r, n) -> new Offer(r.getString(1), r.getString(2), r.getString(3),
                r.getBigDecimal(4), r.getString(5)), seller ? new Object[]{id,rev} : new Object[]{id,rev,actor});
    }

    public String submit(String id, String buyer, BigDecimal amount) {
        Item item = listed(id);
        if (item.getSellerId().equals(buyer)) throw BusinessError.forbidden("不能向自己出价");
        if (amount.compareTo(minimum) < 0 || amount.compareTo(maximum) > 0)
            throw BusinessError.input("出价须在 " + minimum + " 至 " + maximum + " 元之间");
        if (amount.compareTo(item.getPrice()) >= 0) throw BusinessError.input("出价须低于商品标价");
        long rev = revision(id);
        int active = db.queryForObject("""
                SELECT COUNT(*) FROM item_price_offer WHERE item_id=? AND listing_revision=? AND buyer_id=?
                AND status IN ('PENDING','ACCEPTED')
                """, Integer.class, id, rev, buyer);
        if (active > 0) throw BusinessError.conflict("你已有待处理或已接受的出价");
        String offer = UUID.randomUUID().toString();
        db.update("INSERT INTO item_price_offer(id,item_id,buyer_id,listing_revision,amount,status) VALUES (?,?,?,?,?,'PENDING')",
                offer, id, buyer, rev, amount);
        notices.notifyOnce("PRICE_OFFER", "ITEM", id, item.getSellerId(), offer, "收到买家出价", item.getTitle() + " · ¥" + amount);
        return offer;
    }

    public void decide(String id, String seller, String offer, boolean accept) {
        Item item = listed(id);
        if (!item.getSellerId().equals(seller)) throw BusinessError.forbidden("仅商品卖家可处理出价");
        long rev = revision(id);
        String decision = accept ? "ACCEPTED" : "REJECTED";
        var rows = db.query("SELECT buyer_id,status FROM item_price_offer WHERE id=? AND item_id=? AND listing_revision=?",
                (r,n) -> List.of(r.getString(1),r.getString(2)), offer,id,rev);
        if (rows.isEmpty()) throw BusinessError.missing("出价不存在或已过期");
        String status = rows.get(0).get(1);
        if (status.equals(decision)) return;
        if (!status.equals("PENDING")) throw BusinessError.conflict("该出价已处理");
        db.update("UPDATE item_price_offer SET status=? WHERE id=?", decision, offer);
        notices.notifyOnce("PRICE_OFFER", "ITEM", id, rows.get(0).get(0), offer + decision,
                accept ? "卖家已接受出价" : "卖家已拒绝出价", item.getTitle());
    }

    // 下单事务已占用商品，但尚未写入本次状态流转日志。
    public BigDecimal checkoutPrice(Item item, String buyer) {
        var prices = db.queryForList("""
                SELECT amount FROM item_price_offer WHERE item_id=? AND listing_revision=? AND buyer_id=? AND status='ACCEPTED'
                """, BigDecimal.class, item.getId(), revision(item.getId()), buyer);
        return prices.isEmpty() ? item.getPrice() : prices.get(0);
    }
}
