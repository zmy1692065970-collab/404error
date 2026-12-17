package com.campus.trade.api;

import com.campus.trade.service.ConsultationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/wanted")
@PreAuthorize("hasAuthority('TRADE_HISTORY')")
public class WantedController {
    private final JdbcTemplate db;
    private final ConsultationService consultations;

    public WantedController(JdbcTemplate db, ConsultationService consultations) {
        this.db = db;
        this.consultations = consultations;
    }

    public record PostForm(@NotBlank @Size(max=60) String title, @NotNull @Size(max=500) String description,
                           @NotNull @DecimalMin("0.01") @Digits(integer=8, fraction=2) BigDecimal budget) {}
    public record Post(String id, String title, String description, BigDecimal budget, boolean mine,
                       String nickname, boolean closed, LocalDateTime createdAt, int replyCount) {}

    @GetMapping
    public ApiResponse<?> list(Authentication actor, @RequestParam(defaultValue="false") boolean mine,
                               @RequestParam(defaultValue="1") int page) {
        if (page < 1) throw BusinessError.input("页码无效");
        var rows = db.query("""
                SELECT p.*, u.nickname, (SELECT COUNT(*) FROM consultation c WHERE c.wanted_id=p.id AND EXISTS
                        (SELECT 1 FROM consultation_message m WHERE m.consultation_id=c.id)) AS available_replies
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

    @GetMapping("/{id}/consultations")
    public ApiResponse<?> conversations(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(consultations.wantedThreads(actor.getName(), id));
    }

    @PostMapping("/{id}/consultations")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> contact(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(consultations.openWanted(actor.getName(), id));
    }
}
