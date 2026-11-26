package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.*;
import com.campus.trade.repo.UserRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/**
 * 举报证据：仅已认证且状态正常的学生可上传；先暂存再随举报单关联。
 * 图片只通过短时签名地址展示，且每次内部查看都写入审计记录，不提供导出。
 */
@Service
public class ReportEvidenceStore {
    private static final int MAX_PER_REPORT = 3;

    public record Link(String id, String url) {}

    private record Row(String id, String objectKey) {}

    private final JdbcTemplate db;
    private final ItemMediaStore media;
    private final UserRepository users;

    public ReportEvidenceStore(JdbcTemplate db, ItemMediaStore media, UserRepository users) {
        this.db = db;
        this.media = media;
        this.users = users;
    }

    @Transactional
    public String upload(String actor, MultipartFile file) {
        var account =
                users.findById(actor).orElseThrow(() -> BusinessError.forbidden("请先登录"));
        if (account.getAccountStatus() != AccountStatus.ACTIVE
                || account.getVerificationStatus() != VerificationStatus.VERIFIED
                || account.getRole() != Role.STUDENT)
            throw BusinessError.forbidden("仅已认证且状态正常的学生可上传举报证据");
        var image = ImageContent.read(file);
        // 对象名限定到上传人，避免不同用户相同图片互相覆盖或探测。
        String key = actor + "/" + image.digest();
        var existing =
                db.queryForList(
                        """
                        SELECT id FROM report_evidence
                        WHERE uploader_id = ? AND object_key = ? AND report_id IS NULL
                        """,
                        String.class,
                        actor,
                        key);
        if (!existing.isEmpty()) return existing.get(0);
        media.putEvidence(key, image);
        String id = UUID.randomUUID().toString();
        db.update(
                "INSERT INTO report_evidence(id, uploader_id, object_key) VALUES (?, ?, ?)",
                id,
                actor,
                key);
        return id;
    }

    /** 提交举报的同一事务内关联证据；任一无效则整体回滚。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void attach(String reportId, String reporterId, List<String> ids) {
        if (ids == null
                || ids.isEmpty()
                || ids.size() > MAX_PER_REPORT
                || new HashSet<>(ids).size() != ids.size()) {
            throw BusinessError.input("请上传 1 至 3 张不同的举报证据");
        }
        for (String id : ids) {
            int updated =
                    db.update(
                            """
                            UPDATE report_evidence SET report_id = ?
                            WHERE id = ? AND uploader_id = ? AND report_id IS NULL
                            """,
                            reportId,
                            id,
                            reporterId);
            if (updated != 1) throw BusinessError.input("举报证据无效，请重新上传");
        }
    }

    /** 仅内部人员可查看；每次查看写审计（查看人/时间/举报单号），禁止导出。 */
    @Transactional
    public List<Link> links(String reportId, String actor, boolean staff) {
        if (!staff) throw BusinessError.forbidden("仅审核员或管理员可查看举报证据");
        var rows =
                db.query(
                        """
                        SELECT id, object_key FROM report_evidence
                        WHERE report_id = ? ORDER BY created_at, id
                        """,
                        (r, n) -> new Row(r.getString(1), r.getString(2)),
                        reportId);
        if (rows.isEmpty()) return List.of();
        db.update(
                "INSERT INTO report_evidence_view(report_id, actor_id) VALUES (?, ?)",
                reportId,
                actor);
        return rows.stream()
                .map(row -> new Link(row.id(), media.evidenceUrl(row.objectKey())))
                .toList();
    }

    public long viewCount(String reportId) {
        Long count =
                db.queryForObject(
                        "SELECT COUNT(*) FROM report_evidence_view WHERE report_id = ?",
                        Long.class,
                        reportId);
        return count == null ? 0 : count;
    }
}
