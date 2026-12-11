package tw.gigradar;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import tw.gigradar.task.NotificationSchemaMigration;

class NotificationSchemaMigrationTest {

    @Test
    void makesLegacyEventColumnNullable() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1");
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE notifications (event_id INTEGER NOT NULL)");
        }

        new NotificationSchemaMigration(dataSource).run(new DefaultApplicationArguments(new String[0]));

        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            try (ResultSet columns = metadata.getColumns(connection.getCatalog(), null, null, null)) {
                while (columns.next()) {
                    if ("notifications".equalsIgnoreCase(columns.getString("TABLE_NAME"))
                            && "event_id".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) {
                        assertThat(columns.getInt("NULLABLE")).isEqualTo(DatabaseMetaData.columnNullable);
                        return;
                    }
                }
            }
        }
        throw new AssertionError("notifications.event_id not found");
    }
}
