package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@Service
public class HandoverEvidence {
    public record Link(String id, String url) {}
    private record Parties(String buyer, String seller, String status, String terminationRequester) {}
    private final JdbcTemplate db;
    private final ItemMediaStore media;

    public HandoverEvidence(JdbcTemplate db, ItemMediaStore media) {
        this.db = db;
        this.media = media;
    }

    private Parties order(String id, boolean lock) {
        String sql = "SELECT buyer_id,seller_id,status,termination_requester FROM order_ticket WHERE id=?";
        return db.query(lock ? sql + " FOR UPDATE" : sql,
                (r, n) -> new Parties(r.getString(1), r.getString(2), r.getString(3), r.getString(4)), id)
                .stream().findFirst().orElseThrow(() -> BusinessError.missing("订单不存在"));
    }

    @Transactional
    public String upload(String orderId, String actor, MultipartFile file) {
        Parties parties = order(orderId, true);
        if (!actor.equals(parties.seller())) throw BusinessError.forbidden("仅卖家可上传交付凭证");
        if (parties.terminationRequester() != null) throw BusinessError.conflict("正在协商取消订单，暂时无法上传交付凭证");
        if (!"PENDING_HANDOVER".equals(parties.status()) || Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM handover_record WHERE order_id=?)", Boolean.class, orderId))) {
            throw BusinessError.conflict("当前订单无法上传交付凭证");
        }
        var image = ImageContent.read(file);
        // 对象名限定到订单，同一张照片重试时复用原上传记录。
        String key = orderId + "/" + image.digest();
        var existing = db.queryForList("SELECT id FROM handover_evidence WHERE order_id=? AND object_key=?",
                String.class, orderId, key);
        if (!existing.isEmpty()) return existing.get(0);
        String id = UUID.randomUUID().toString();
        media.putEvidence(key, image);
        db.update("INSERT INTO handover_evidence(id, order_id, object_key) VALUES (?, ?, ?)", id, orderId, key);
        return id;
    }

    /** 单张凭证只能随所属订单的交付事务一起提交；任一凭证无效时整体回滚。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void attach(String orderId, List<String> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > 3 || new HashSet<>(ids).size() != ids.size()) {
            throw BusinessError.input("请选择 1 至 3 张不同的交付凭证");
        }
        for (String id : ids) {
            if (db.update("UPDATE handover_evidence SET attached=true WHERE order_id=? AND id=? AND attached=false",
                    orderId, id) != 1) throw BusinessError.input("交付凭证无效，请重新选择");
        }
    }

    @Transactional
    public List<Link> links(String orderId, String actor, boolean staff) {
        Parties parties = order(orderId, false);
        if (!staff && !actor.equals(parties.seller()) && !actor.equals(parties.buyer())) {
            throw BusinessError.forbidden("无权查看此订单的交付凭证");
        }
        var links = db.query("""
                SELECT id, object_key FROM handover_evidence
                WHERE order_id=? AND attached=true ORDER BY created_at,id
                """, (r,n) -> new Link(r.getString(1), media.evidenceUrl(r.getString(2))), orderId);
        if (!links.isEmpty()) db.update("INSERT INTO handover_evidence_view(order_id,actor_id) VALUES (?,?)", orderId, actor);
        return links;
    }
}
