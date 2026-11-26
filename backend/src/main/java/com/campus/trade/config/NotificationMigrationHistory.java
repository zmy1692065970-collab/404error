package com.campus.trade.config;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.stereotype.Component;

/** 两个分支曾分别发布 V9。按已执行脚本选取原件，让 Flyway 继续检查原始校验和。 */
@Component
public class NotificationMigrationHistory implements FlywayConfigurationCustomizer {
    @Override
    public void customize(FluentConfiguration config) {
        try (Connection connection = config.getDataSource().getConnection()) {
            String schema = config.getDefaultSchema();
            if (schema == null) {
                String[] schemas = config.getSchemas();
                schema = schemas.length == 0 ? connection.getSchema() : schemas[0];
            }
            String directory = appliedLocalVersion(connection, schema, config.getTable()) ? "local" : "team";
            var locations = new ArrayList<>(Arrays.asList(config.getLocations()));
            locations.add(new Location("classpath:db/history/" + directory));
            config.locations(locations.toArray(Location[]::new));
        } catch (SQLException exception) {
            throw new IllegalStateException("无法读取 Flyway 迁移历史", exception);
        }
    }

    private boolean appliedLocalVersion(Connection connection, String schema, String table) throws SQLException {
        // 首次安装或 V8 以前的数据库统一使用协作分支的 V9。
        var metadata = connection.getMetaData();
        try (var tables = metadata.getTables(connection.getCatalog(), schema, table, null)) {
            boolean found = false;
            while (tables.next()) {
                if (table.equals(tables.getString("TABLE_NAME")) && schema.equals(tables.getString("TABLE_SCHEM"))) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        String sql = "SELECT \"script\" FROM " + quote(schema) + "." + quote(table)
                + " WHERE \"version\" = '9' AND \"success\" = TRUE";
        try (var query = connection.prepareStatement(sql); var rows = query.executeQuery()) {
            return rows.next() && "V9__notification_outbox.sql".equals(rows.getString(1));
        }
    }

    private String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }
}
