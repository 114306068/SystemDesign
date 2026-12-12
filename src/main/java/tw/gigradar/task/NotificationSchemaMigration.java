package tw.gigradar.task;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Allows eventless order notifications in databases created before notifications became generic. */
@Component
@Profile("!export-schema")
public class NotificationSchemaMigration implements ApplicationRunner {

    private final DataSource dataSource;

    public NotificationSchemaMigration(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            int nullable = notificationEventColumnNullable(metadata, connection.getCatalog());
            if (nullable == DatabaseMetaData.columnNullable) return;
            if (nullable != DatabaseMetaData.columnNoNulls) {
                throw new SQLException("Could not determine whether notifications.event_id allows null values");
            }

            String database = metadata.getDatabaseProductName().toLowerCase(Locale.ROOT);
            String sql;
            if (database.contains("mysql") || database.contains("mariadb")) {
                sql = "ALTER TABLE notifications MODIFY COLUMN event_id INTEGER NULL";
            } else if (database.contains("h2") || database.contains("postgresql")) {
                // Render 上用 Postgres，語法跟 H2 一樣
                sql = "ALTER TABLE notifications ALTER COLUMN event_id DROP NOT NULL";
            } else {
                throw new SQLException("Unsupported database for notifications.event_id migration: " + database);
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private static int notificationEventColumnNullable(DatabaseMetaData metadata, String catalog) throws SQLException {
        try (ResultSet columns = metadata.getColumns(catalog, null, null, null)) {
            while (columns.next()) {
                if ("notifications".equalsIgnoreCase(columns.getString("TABLE_NAME"))
                        && "event_id".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) {
                    return columns.getInt("NULLABLE");
                }
            }
        }
        throw new SQLException("Could not find notifications.event_id");
    }
}
