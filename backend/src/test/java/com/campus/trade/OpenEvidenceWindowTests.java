package com.campus.trade;

import com.campus.trade.domain.Role;
import com.campus.trade.domain.UserAccount;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.service.ReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("demo")
class OpenEvidenceWindowTests {
    @Autowired ReportService reports;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate db;

    @Test
    void defaultWindowRemainsOpenUntilAReviewerResumesTheCase() {
        String reviewer = db.queryForObject("SELECT id FROM user_account WHERE role='AUDITOR' LIMIT 1", String.class);
        String reporter = student("20269741");
        String target = student("20269742");
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO report_ticket(id, reporter_id, reported_user_id, description, status, claimed_by) "
                        + "VALUES (?, ?, ?, '测试人工核实', 'VERIFYING', ?)", id, reporter, target, reviewer);

        var ticket = reports.requestEvidence(id, reviewer, "请提供商品页面截图");
        assertNull(ticket.getEvidenceDeadline());
        reports.returnExpiredEvidenceToQueue();
        assertTrue(reports.mineOne(id, reporter).canSupplement());
        assertEquals("VERIFYING", reports.claim(id, reviewer).getStatus().name());
        assertFalse(reports.mineOne(id, reporter).canSupplement());
    }

    private String student(String number) {
        var account = new UserAccount(number, "测试同学", "测试", "测试学院", null, Role.STUDENT);
        return users.save(account.markDemoVerified()).getId();
    }
}
