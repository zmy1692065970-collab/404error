package com.campus.trade.identity;

import static com.campus.trade.api.BusinessError.*;
import static com.campus.trade.identity.AuthApplication.Stage.*;

import com.campus.trade.domain.*;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.service.StateHistory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;

@Service
public class VerificationService {
    private final UserRepository users;
    private final ApplicationRepository applications;
    private final CampusIdentityAdapter adapter;
    private final StateHistory history;
    private final TransactionTemplate tx;
    private final boolean fallback;
    private final String domain;
    private final CampusCodeMailer mailer;
    private final JdbcTemplate db;
    private final PrivateFields crypto;
    private final SecureRandom random = new SecureRandom();

    public VerificationService(
            UserRepository users,
            ApplicationRepository applications,
            CampusIdentityAdapter adapter,
            StateHistory history,
            TransactionTemplate tx,
            CampusCodeMailer mailer,
            JdbcTemplate db,
            PrivateFields crypto,
            @Value("${app.identity.fallback-enabled:false}") boolean fallback,
            @Value("${app.identity.email-domain:}") String domain) {
        this.users = users;
        this.applications = applications;
        this.adapter = adapter;
        this.history = history;
        this.tx = tx;
        this.mailer = mailer;
        this.db = db;
        this.crypto = crypto;
        this.fallback = fallback;
        this.domain = domain;
    }

    private record Attempt(String id, int attempt, CampusIdentityAdapter.Claims claims) {}

    public record Status(
            String id,
            String stage,
            String source,
            int failures,
            boolean fallbackAvailable,
            String emailDomain,
            String adapterSource) {}

    public record ReviewCard(
            String id, String studentId, String realName, String college, String email) {}

    public Status status(String id) {
        return view(latest(id));
    }

    private AuthApplication latest(String id) {
        return applications.findFirstByUserIdOrderBySubmittedAtDesc(id).orElse(null);
    }

    private Status view(AuthApplication app) {
        boolean allow =
                fallback
                        && !domain.isBlank()
                        && app != null
                        && app.getStage() == UNAVAILABLE
                        && "IF01".equals(app.getSource());
        return new Status(
                app == null ? null : app.getId(),
                app == null ? "NONE" : app.getStage().name(),
                app == null ? null : app.getSource(),
                app == null ? 0 : app.getFailures(),
                allow,
                allow ? domain : null,
                adapter.source());
    }

    private UserAccount lock(String userId) {
        return users.lockAccount(userId).orElseThrow(() -> missing("账号不存在"));
    }

    private void eligible(UserAccount u) {
        if (u.getRole() != Role.STUDENT
                || (u.getAccountStatus() != AccountStatus.UNVERIFIED
                        && u.getAccountStatus() != AccountStatus.VERIFYING))
            throw forbidden("当前账号不能申请认证");
    }

    private void account(
            UserAccount u, AccountStatus next, VerificationStatus verification, String actor) {
        var old = u.getAccountStatus();
        u.setAccountStatus(next);
        u.setVerificationStatus(verification);
        if (old != next)
            history.record("ACCOUNT", u.getId(), old.name(), next.name(), actor, "校园认证");
    }

    private void stage(
            AuthApplication app, AuthApplication.Stage next, String actor, String reason) {
        var old = app.getStage();
        app.setStage(next);
        history.record(
                "AUTH_APPLICATION",
                app.getId(),
                old == null ? null : old.name(),
                next.name(),
                actor,
                reason);
    }

    private Attempt start(String id) {
        var u = lock(id);
        eligible(u);
        var app = latest(id);
        if (app == null || app.getStage() == REJECTED || app.getStage() == EXPIRED) {
            app = new AuthApplication();
            app.setUserId(id);
        } else if (app.getStage() != INVALID && app.getStage() != UNAVAILABLE) {
            throw conflict("已有认证申请正在处理");
        }
        app.clearEmailCode();
        app.setEmail(null);
        app.setEmailVerifiedAt(null);
        app.setSource(adapter.source());
        app.setAttempt(app.getAttempt() + 1);
        app.setLastAttemptAt(LocalDateTime.now());
        stage(app, CHECKING, id, "提交票据");
        applications.save(app);
        account(u, AccountStatus.VERIFYING, VerificationStatus.PENDING, id);
        return new Attempt(
                app.getId(),
                app.getAttempt(),
                new CampusIdentityAdapter.Claims(
                        u.getStudentId(), u.getRealName(), u.getCollege()));
    }

    /** 发起申请先提交事务，再调用外部服务。旧结果必须同时匹配申请、尝试序号和当前账号状态。 */
    public Status submit(String id, String ticket) {
        Attempt call = tx.execute(s -> start(id));
        var result = adapter.check(ticket, call.claims());
        return tx.execute(
                s -> {
                    var u = lock(id);
                    var app = latest(id);
                    if (app == null
                            || !app.getId().equals(call.id())
                            || app.getAttempt() != call.attempt()
                            || app.getStage() != CHECKING
                            || u.getAccountStatus() != AccountStatus.VERIFYING)
                        throw conflict("申请或账号状态已变更，请刷新查看");
                    if (result == CampusIdentityAdapter.Result.UNAVAILABLE) {
                        if (app.getUnavailableSince() == null)
                            app.setUnavailableSince(app.getLastAttemptAt());
                        stage(app, UNAVAILABLE, "SYSTEM", "校园服务不可用");
                    } else {
                        app.setUnavailableSince(null);
                        if (result == CampusIdentityAdapter.Result.APPROVED)
                            approve(app, u, "SYSTEM");
                        else invalid(app, u, "SYSTEM");
                    }
                    return view(app);
                });
    }

    private void approve(AuthApplication app, UserAccount u, String actor) {
        stage(app, APPROVED, actor, "材料核对通过");
        u.setVerificationSource(app.getSource());
        account(u, AccountStatus.ACTIVE, VerificationStatus.VERIFIED, actor);
    }

    private void invalid(AuthApplication app, UserAccount u, String actor) {
        app.setFailures(app.getFailures() + 1);
        if (app.getFailures() >= 3) {
            stage(app, REJECTED, actor, "材料连续三次未通过");
            account(u, AccountStatus.UNVERIFIED, VerificationStatus.UNVERIFIED, actor);
        } else stage(app, INVALID, actor, "材料核对未通过，请重新提交");
    }

    private AuthApplication fallbackApplication(String owner, String applicationId) {
        var user = lock(owner);
        eligible(user);
        var app = latest(owner);
        if (app == null || !app.getId().equals(applicationId)) throw missing("申请不存在");
        if (!view(app).fallbackAvailable() || user.getAccountStatus() != AccountStatus.VERIFYING
                || !LocalDateTime.now().isBefore(deadline(app.getUnavailableSince())))
            throw conflict("当前申请不支持降级认证");
        return app;
    }

    private String campusAddress(String email) {
        int at = email.indexOf('@');
        if (at <= 0 || !email.substring(at + 1).equalsIgnoreCase(domain))
            throw input("请使用指定校园域名的邮箱");
        return email.substring(0, at + 1) + domain.toLowerCase(Locale.ROOT);
    }

    private String digest(AuthApplication app, String address, String code) {
        return crypto.index(String.join("|", "campus-email-code-v1", app.getId(), app.getUserId(),
                Integer.toString(app.getAttempt()), address, code));
    }

    // The caller holds the account lock, including across application or address changes.
    private void reserveSend(String owner, LocalDateTime now) {
        db.update("delete from campus_email_send where user_id=? and sent_at<=?", owner, now.minusHours(1));
        var recent = db.queryForList("select sent_at from campus_email_send where user_id=? order by sent_at desc",
                LocalDateTime.class, owner);
        if (recent.size() >= 5 || (!recent.isEmpty() && recent.get(0).isAfter(now.minusSeconds(60))))
            throw conflict("验证码发送过于频繁，请稍后重试");
        db.update("insert into campus_email_send(user_id,sent_at) values(?,?)", owner, now);
    }

    public Status sendCode(String owner, String applicationId, String email) {
        String address = campusAddress(email);
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        String reserved = tx.execute(s -> {
            var app = fallbackApplication(owner, applicationId);
            var now = LocalDateTime.now();
            reserveSend(owner, now);
            app.setEmail(address);
            app.setEmailCodeDigest(digest(app, address, code));
            app.setEmailCodeExpiresAt(now.plusMinutes(10));
            app.setEmailCodeAttempts(0);
            return app.getEmailCodeDigest();
        });
        try {
            mailer.deliver(address, code);
        } catch (RuntimeException failure) {
            tx.executeWithoutResult(s -> {
                lock(owner);
                var app = latest(owner);
                if (app != null && reserved.equals(app.getEmailCodeDigest())) app.clearEmailCode();
            });
            throw external("校园邮件无法投递，请稍后重试");
        }
        return status(owner);
    }

    public Status fallback(String owner, String applicationId, String email, String code) {
        String address = campusAddress(email);
        Status result = tx.execute(s -> {
            var app = fallbackApplication(owner, applicationId);
            var now = LocalDateTime.now();
            if (app.getEmailCodeDigest() == null || !now.isBefore(app.getEmailCodeExpiresAt()))
                return null;
            if (!MessageDigest.isEqual(app.getEmailCodeDigest().getBytes(StandardCharsets.US_ASCII),
                    digest(app, address, code).getBytes(StandardCharsets.US_ASCII))) {
                app.setEmailCodeAttempts(app.getEmailCodeAttempts() + 1);
                if (app.getEmailCodeAttempts() >= 5) app.clearEmailCode();
                return null;
            }
            app.clearEmailCode();
            app.setEmailVerifiedAt(now);
            app.setSource("MANUAL_FALLBACK");
            stage(app, MANUAL, owner, "校园邮箱验证码已核对，等待人工审核");
            return view(app);
        });
        // Return the error after committing the failed-attempt counter.
        if (result == null) throw input("验证码无效或已过期");
        return result;
    }

    private void reviewer(String id) {
        var u = users.findById(id).orElseThrow();
        if (u.getAccountStatus() != AccountStatus.ACTIVE
                || u.getVerificationStatus() != VerificationStatus.VERIFIED
                || (u.getRole() != Role.AUDITOR && u.getRole() != Role.ADMIN))
            throw forbidden("仅授权审核人员可查看身份材料");
    }

    public List<ReviewCard> pending(String actor) {
        reviewer(actor);
        return applications.findByStageOrderBySubmittedAt(MANUAL).stream()
                .map(
                        app -> {
                            var u = users.findById(app.getUserId()).orElseThrow();
                            return new ReviewCard(
                                    app.getId(),
                                    u.getStudentId(),
                                    u.getRealName(),
                                    u.getCollege(),
                                    app.getEmail());
                        })
                .toList();
    }

    public Status review(String actor, String applicationId, boolean approved) {
        return tx.execute(
                s -> {
                    reviewer(actor);
                    String owner =
                            applications.ownerOf(applicationId).orElseThrow(() -> missing("申请不存在"));
                    if (actor.equals(owner)) throw forbidden("不能审核本人申请");
                    var u = lock(owner);
                    var app = latest(owner);
                    if (app == null
                            || !app.getId().equals(applicationId)
                            || app.getStage() != MANUAL
                            || app.getEmailVerifiedAt() == null
                            || u.getAccountStatus() != AccountStatus.VERIFYING)
                        throw conflict("申请状态已变更");
                    if (approved) approve(app, u, actor);
                    else invalid(app, u, actor);
                    return view(app);
                });
    }

    public static LocalDateTime deadline(LocalDateTime from) {
        LocalDateTime end = from;
        for (int days = 0; days < 3; ) {
            end = end.plusDays(1);
            if (end.getDayOfWeek().getValue() <= 5) days++;
        }
        return end;
    }

    @Scheduled(fixedDelayString = "${app.identity.scan-ms:60000}")
    public void expire() {
        var now = LocalDateTime.now();
        // 进程中断时外部应答可能丢失，释放长时间 CHECKING 的尝试，允许本人再次提交。
        var candidates =
                new ArrayList<>(
                        applications.findByStageAndLastAttemptAtBefore(
                                CHECKING, now.minusMinutes(1)));
        candidates.addAll(applications.findByStageOrderBySubmittedAt(UNAVAILABLE));
        for (var candidate : candidates)
            tx.executeWithoutResult(
                    s -> {
                        var u = lock(candidate.getUserId());
                        var app = latest(u.getId());
                        if (app == null
                                || !app.getId().equals(candidate.getId())
                                || u.getAccountStatus() != AccountStatus.VERIFYING) return;
                        if (app.getStage() == CHECKING
                                && app.getLastAttemptAt().isBefore(now.minusMinutes(1))) {
                            if (app.getUnavailableSince() == null)
                                app.setUnavailableSince(app.getLastAttemptAt());
                            stage(app, UNAVAILABLE, "SYSTEM", "校园服务应答超时");
                        }
                        if (app.getStage() == UNAVAILABLE
                                && now.isAfter(deadline(app.getUnavailableSince()))) {
                            stage(app, EXPIRED, "SYSTEM", "连续不可用超过三个工作日");
                            account(
                                    u,
                                    AccountStatus.UNVERIFIED,
                                    VerificationStatus.UNVERIFIED,
                                    "SYSTEM");
                        }
                    });
    }
}
