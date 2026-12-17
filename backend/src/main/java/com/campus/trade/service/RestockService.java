package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.Category;
import com.campus.trade.domain.Item;
import com.campus.trade.notify.OutboxWriter;
import com.campus.trade.repo.CategoryRepository;
import com.campus.trade.repo.UserRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class RestockService {
    private final JdbcTemplate db;
    private final UserRepository users;
    private final CategoryRepository categories;
    private final OutboxWriter notices;

    public RestockService(JdbcTemplate db, UserRepository users, CategoryRepository categories, OutboxWriter notices) {
        this.db = db;
        this.users = users;
        this.categories = categories;
        this.notices = notices;
    }

    public record Subscription(String id, String categoryId, String title, BigDecimal maxPrice) {}

    public List<Subscription> list(String user) {
        return db.query("""
                SELECT id, category_id, title, max_price FROM restock_subscription
                WHERE user_id=? ORDER BY created_at DESC, id
                """, (row, i) -> new Subscription(row.getString(1), row.getString(2), row.getString(3),
                row.getBigDecimal(4)), user);
    }

    public void subscribe(String user, String category, String title, BigDecimal budget) {
        if (title == null || title.strip().length() < 4 || title.strip().length() > 40)
            throw BusinessError.input("请输入 4 至 40 字的完整商品标题");
        if (category == null || categories.findById(category).filter(Category::isActive).isEmpty())
            throw BusinessError.input("请选择有效的商品分类");
        validateBudget(budget);
        users.lockAccount(user).orElseThrow(() -> BusinessError.missing("账号不存在"));
        String key = title.strip().toLowerCase(Locale.ROOT);
        int updated = db.update("UPDATE restock_subscription SET max_price=? WHERE user_id=? AND category_id=? AND title_key=?",
                budget, user, category, key);
        if (updated == 0) db.update("""
                INSERT INTO restock_subscription(id, user_id, category_id, title, title_key, max_price)
                VALUES (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID().toString(), user, category, title.strip(), key, budget);
    }

    public void setBudget(String user, String id, BigDecimal budget) {
        validateBudget(budget);
        if (db.update("UPDATE restock_subscription SET max_price=? WHERE id=? AND user_id=?", budget, id, user) == 0)
            throw BusinessError.missing("订阅不存在");
    }

    public void cancel(String user, String id) {
        if (db.update("DELETE FROM restock_subscription WHERE id=? AND user_id=?", id, user) == 0)
            throw BusinessError.missing("订阅不存在");
    }

    private void validateBudget(BigDecimal budget) {
        if (budget != null && (budget.scale() > 2 || budget.signum() < 0 || budget.compareTo(new BigDecimal("99999999.99")) > 0))
            throw BusinessError.input("预算须在 0 至 99999999.99 元之间，最多两位小数");
    }

    public void notifyMatches(Item item) {
        if (!ItemVisibility.listed(item)) return;
        db.query("""
                SELECT id, user_id FROM restock_subscription
                WHERE category_id=? AND title_key=? AND user_id<>? AND (max_price IS NULL OR max_price>=?)
                """, (RowCallbackHandler) row ->
                notices.notifyOnce("RESTOCK_MATCH", "ITEM", item.getId(), row.getString("user_id"), row.getString("id"),
                        "订阅的同款已上架", item.getTitle() + "，售价 ¥" + item.getPrice().toPlainString()),
                item.getCategoryId(), item.getTitle().strip().toLowerCase(Locale.ROOT), item.getSellerId(), item.getPrice());
    }
}
