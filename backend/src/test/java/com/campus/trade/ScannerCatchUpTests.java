package com.campus.trade;

import com.campus.trade.domain.Role;
import com.campus.trade.domain.UserAccount;
import com.campus.trade.notify.StateChangeScannerJob;
import com.campus.trade.notify.NotificationDispatcher;
import com.campus.trade.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {"campus.notify.scan-initial-delay-ms=3600000", "campus.notify.relay-initial-delay-ms=3600000"})
@ActiveProfiles("demo")
class ScannerCatchUpTests {
    @Autowired JdbcTemplate db;
    @Autowired NotificationDispatcher dispatcher;
    @Autowired UserRepository users;
    @Autowired StateChangeScannerJob scanner;
    @Autowired AutowireCapableBeanFactory beans;

    @Test
    void catchesOlderMissingNoticeBeyond300TiedRowsAndRevisitsEarlierIds() {
        String seller = users.save(new UserAccount("scanuser", "卖家", "卖家", "学院", "unused", Role.STUDENT)).getId();
        String buyer = users.save(new UserAccount("scanbuyer", "买家", "买家", "学院", "unused", Role.STUDENT)).getId();
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i <= 300; i++) {
            String suffix = "%03d".formatted(i);
            LocalDateTime created = i == 300 ? now.minusYears(1) : now;
            db.update("""
                    INSERT INTO item(id, seller_id, title, status, created_at, version, view_count)
                    VALUES (?, ?, '教材', 'LISTED', ?, 0, 0)
                    """, "scan-item-" + suffix, seller, created);
            db.update("""
                    INSERT INTO order_ticket(id, item_id, seller_id, buyer_id, status, paid_offline, created_at)
                    VALUES (?, ?, ?, ?, 'COMPLETED', true, ?)
                    """, "scan-order-" + suffix, "scan-item-" + suffix, seller, buyer, created);
            db.update("""
                    INSERT INTO report_ticket(id, reporter_id, reported_user_id, description, status, created_at)
                    VALUES (?, ?, ?, '测试举报', 'PENDING', ?)
                    """, "scan-report-" + suffix, buyer, seller, created);
        }
        scanner.scanOnce();
        assertTrue(eventCount("scan-item-%") <= 300);
        assertTrue(eventCount("scan-order-%") <= 600);
        assertTrue(eventCount("scan-report-%") <= 300);
        StateChangeScannerJob restarted = beans.createBean(StateChangeScannerJob.class);
        restarted.scanOnce();
        assertEquals(301, eventCount("scan-item-%"));
        assertEquals(602, eventCount("scan-order-%"));
        assertEquals(301, eventCount("scan-report-%"));
        // 最旧商品已被补采，投递重试后，卖家的实际收件箱仍只有一条通知。
        String oldestEvent = db.queryForObject("select id from event_outbox where aggregate_id=?",
                String.class, "scan-item-300");
        dispatcher.dispatchOne(oldestEvent, LocalDateTime.now());
        dispatcher.dispatchOne(oldestEvent, LocalDateTime.now());
        assertEquals(1, db.queryForObject("select count(*) from notification where recipient_id=? and ref_id=?",
                Integer.class, seller, "scan-item-300"));
        db.update("delete from event_outbox where aggregate_id='scan-item-000'");
        CompletableFuture.allOf(CompletableFuture.runAsync(scanner::scanOnce),
                CompletableFuture.runAsync(restarted::scanOnce)).join();
        assertEquals(301, eventCount("scan-item-%"));
        assertEquals(602, eventCount("scan-order-%"));
        assertEquals(301, eventCount("scan-report-%"));
        assertEquals(301, db.queryForObject("select count(distinct aggregate_id) from event_outbox "
                + "where aggregate_id like 'scan-item-%'", Integer.class));
    }

    private int eventCount(String idPattern) {
        return db.queryForObject("select count(*) from event_outbox where aggregate_id like ?", Integer.class, idPattern);
    }
}
