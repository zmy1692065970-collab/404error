package com.campus.trade.api;

import com.campus.trade.domain.ItemStatus;
import com.campus.trade.notify.OutboxWriter;
import com.campus.trade.repo.ItemRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/wanted")
@PreAuthorize("hasAuthority('TRADE_HISTORY')")
public class WantedController {
    private final JdbcTemplate db;
    private final ItemRepository items;
    private final OutboxWriter notices;

    public WantedController(JdbcTemplate db, ItemRepository items, OutboxWriter notices) {
        this.db = db;
        this.items = items;
        this.notices = notices;
    }

    public record PostForm(@NotBlank @Size(max=60) String title, @NotNull @Size(max=500) String description,
                           @NotNull @DecimalMin("0.01") @Digits(integer=8, fraction=2) BigDecimal budget) {}
    public record ReplyForm(@NotBlank String itemId) {}
    public record Post(String id, String title, String description, BigDecimal budget, boolean mine,
                       String nickname, boolean closed, LocalDateTime createdAt, int replyCount) {}
    public record Reply(String itemId, String title, BigDecimal price, String nickname) {}

    @GetMapping
    public ApiResponse<?> list(Authentication actor, @RequestParam(defaultValue="false") boolean mine,
                               @RequestParam(defaultValue="1") int page) {
        if (page < 1) throw BusinessError.input("页码无效");
        var rows = db.query("""
                SELECT p.*, u.nickname, (SELECT COUNT(*) FROM wanted_reply r JOIN item i ON i.id=r.item_id
                        WHERE r.post_id=p.id AND i.status='LISTED') AS available_replies
                FROM wanted_post p JOIN user_account u ON u.id=p.owner_id
                """ + (mine ? " WHERE p.owner_id=?" : " WHERE p.closed=false") +
                " ORDER BY p.created_at DESC,p.id LIMIT 13 OFFSET ?", (rs, n) -> new Post(rs.getString("id"),
                rs.getString("title"), rs.getString("description"), rs.getBigDecimal("budget"),
                actor.getName().equals(rs.getString("owner_id")), rs.getString("nickname"), rs.getBoolean("closed"),
                rs.getObject("created_at", LocalDateTime.class), rs.getInt("available_replies")),
                mine ? new Object[]{actor.getName(), (page-1L)*12} : new Object[]{(page-1L)*12});
        return ApiResponse.ok(Map.of("items", rows.subList(0, Math.min(12,rows.size())), "hasMore", rows.size()>12));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> publish(Authentication actor, @Valid @RequestBody PostForm form) {
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO wanted_post(id,owner_id,title,description,budget) VALUES(?,?,?,?,?)",
                id, actor.getName(), form.title().strip(), form.description().strip(), form.budget());
        return ApiResponse.ok(Map.of("id", id));
    }

    @PutMapping("/{id}/close")
    public ApiResponse<?> close(Authentication actor, @PathVariable String id) {
        if (db.update("UPDATE wanted_post SET closed=true WHERE id=? AND owner_id=?", id, actor.getName()) != 1)
            throw BusinessError.missing("未找到本人发布的求购");
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/replies")
    public ApiResponse<?> replies(Authentication actor, @PathVariable String id) {
        var rows = db.query("""
                SELECT i.id,i.title,i.price,u.nickname FROM wanted_reply r JOIN wanted_post p ON p.id=r.post_id
                JOIN item i ON i.id=r.item_id JOIN user_account u ON u.id=i.seller_id
                WHERE r.post_id=? AND (p.closed=false OR p.owner_id=?) AND i.status='LISTED'
                ORDER BY r.created_at DESC,i.id
                """, (rs,n) -> new Reply(rs.getString(1),rs.getString(2),rs.getBigDecimal(3),rs.getString(4)),id,actor.getName());
        return ApiResponse.ok(rows);
    }

    @PostMapping("/{id}/replies")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    @Transactional
    public ApiResponse<?> recommend(Authentication actor, @PathVariable String id, @Valid @RequestBody ReplyForm form) {
        var owners = db.queryForList("SELECT owner_id FROM wanted_post WHERE id=? AND closed=false FOR UPDATE", String.class,id);
        if (owners.isEmpty()) throw BusinessError.conflict("这条求购已结束或不存在");
        String owner = owners.get(0);
        if (owner.equals(actor.getName())) throw BusinessError.rule("不能回应自己的求购");
        var item = items.findByIdForUpdate(form.itemId()).orElseThrow(() -> BusinessError.missing("商品不存在"));
        if (!actor.getName().equals(item.getSellerId())) throw BusinessError.forbidden("只能推荐自己发布的商品");
        if (item.getStatus() != ItemStatus.LISTED) throw BusinessError.conflict("只可推荐在售商品");
        if (db.update("INSERT INTO wanted_reply(post_id,item_id) VALUES(?,?) ON CONFLICT DO NOTHING",id,item.getId()) == 1)
            notices.notifyOnce("WANTED_REPLY", "ITEM", item.getId(), owner, id, "有人回应了你的求购", "查看对方推荐的商品：" + item.getTitle());
        return ApiResponse.ok();
    }
}
