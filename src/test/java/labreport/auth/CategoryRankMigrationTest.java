package labreport.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.Test;

import labreport.db.SchemaInitializer;

public class CategoryRankMigrationTest {

    @Test
    public void existingCategoriesReceiveDefaultRank() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:");
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE categories (" +
                    "category_id INTEGER PRIMARY KEY, category_name TEXT NOT NULL UNIQUE, " +
                    "description TEXT, status TEXT, created_at TEXT)");
            statement.execute("INSERT INTO categories (category_id, category_name) VALUES (1, 'Existing')");

            SchemaInitializer.initialize(connection);

            try (ResultSet result = statement.executeQuery(
                    "SELECT rank FROM categories WHERE category_id = 1")) {
                assertTrue(result.next());
                assertEquals(1000, result.getDouble("rank"), 0);
            }
        }
    }
}
