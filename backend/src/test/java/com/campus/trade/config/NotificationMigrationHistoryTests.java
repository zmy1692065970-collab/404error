package com.campus.trade.config;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NotificationMigrationHistoryTests {
    @ParameterizedTest
    @ValueSource(strings = {"fresh", "team", "local"})
    void upgradesAndValidatesTheOriginalV9(String history) {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE";
        var ds = new DriverManagerDataSource(url, "sa", "");
        String common = "classpath:db/migration/common";
        String vendor = "classpath:db/migration/h2";
        var db = new JdbcTemplate(ds);
        if (!history.equals("fresh")) {
            Flyway.configure().dataSource(ds).locations(common, vendor, "classpath:db/history/" + history)
                    .target("9").load().migrate();
            db.update("INSERT INTO scheduled_task_log(id,task_name,run_key,status,started_at) VALUES('fixture','keep','1','DONE',CURRENT_TIMESTAMP)");
        }
        if (!history.equals("fresh")) {
            Flyway.configure().dataSource(ds).locations(common, vendor, "classpath:db/history/" + history)
                    .target("14").load().migrate();
            db.update("INSERT INTO report_ticket(id,description,status,evidence_deadline) VALUES "
                    + "('waiting','pending','PENDING',CURRENT_TIMESTAMP), ('closed','closed','DISMISSED',CURRENT_TIMESTAMP), "
                    + "('unclaimed','new','PENDING',NULL)");
        }
        var config = Flyway.configure().dataSource(ds).locations(common, vendor);
        new NotificationMigrationHistory().customize(config);
        Flyway merged = config.load();
        merged.migrate();
        merged.validate();
        assertEquals("17", merged.info().current().getVersion().toString());
        String expected = history.equals("local") ? "V9__notification_outbox.sql" : "V9__s5_notification.sql";
        assertEquals(expected, db.queryForObject("SELECT script FROM flyway_schema_history WHERE version='9'", String.class));
        if (!history.equals("fresh")) {
            assertEquals(java.util.List.of("waiting"), db.queryForList(
                    "SELECT id FROM report_ticket WHERE evidence_requested", String.class));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM scheduled_task_log WHERE id='fixture'", Integer.class));
        }
        db.update("UPDATE flyway_schema_history SET checksum=0 WHERE version='9'");
        assertThrows(org.flywaydb.core.api.exception.FlywayValidateException.class, merged::validate);
    }
}
