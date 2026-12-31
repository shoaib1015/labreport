package labreport.auth;

import labreport.db.DatabaseManager;
import labreport.logging.AppLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public class CategoryService {

    private static final Logger log = AppLogger.getLogger();

    public static List<Map<String, String>> getAllCategories() {
        try {
            Connection conn = DatabaseManager.getConnection();

            PreparedStatement stmt = conn.prepareStatement(
                    "SELECT category_id, category_name, description, status, rank FROM categories " +
                            "ORDER BY rank, category_name COLLATE NOCASE, category_name");

            ResultSet rs = stmt.executeQuery();

            List<Map<String, String>> categories = new ArrayList<>();
            while (rs.next()) {
                Map<String, String> category = new HashMap<>();
                category.put("id", String.valueOf(rs.getInt("category_id")));
                category.put("category_name", rs.getString("category_name"));
                category.put("description", rs.getString("description"));
                category.put("status", rs.getString("status"));
                category.put("rank", String.valueOf(rs.getDouble("rank")));
                categories.add(category);
            }

            log.info("Fetched " + categories.size() + " categories from database");
            return categories;

        } catch (Exception e) {
            log.severe("Failed to fetch categories: " + e.getMessage());
            throw new RuntimeException(e);
        }
    }

    public static Map<String, String> getCategoryById(int categoryId) {
        try {
            Connection conn = DatabaseManager.getConnection();

            PreparedStatement stmt = conn.prepareStatement(
                    "SELECT category_id, category_name, description, status, rank FROM categories WHERE category_id = ?");

            stmt.setInt(1, categoryId);
            ResultSet rs = stmt.executeQuery();

            Map<String, String> category = new HashMap<>();
            if (rs.next()) {
                category.put("id", String.valueOf(rs.getInt("category_id")));
                category.put("category_name", rs.getString("category_name"));
                category.put("description", rs.getString("description"));
                category.put("status", rs.getString("status"));
                category.put("rank", String.valueOf(rs.getDouble("rank")));
            }

            return category;

        } catch (Exception e) {
            log.severe("Failed to fetch category by id: " + e.getMessage());
            throw new RuntimeException(e);
        }
    }

    public static boolean addCategory(String categoryName, String description, String status, double rank) {
        try {
            Connection conn = DatabaseManager.getConnection();

            // Check for existing category to avoid UNIQUE constraint violation
            PreparedStatement checkStmt = conn.prepareStatement(
                    "SELECT 1 FROM categories WHERE category_name = ? LIMIT 1");
            checkStmt.setString(1, categoryName);
            ResultSet rs = checkStmt.executeQuery();
            if (rs.next()) {
                log.warning("Category already exists: " + categoryName);
                return false;
            }

            PreparedStatement stmt = conn.prepareStatement(
                    "INSERT INTO categories (category_name, description, status, rank, created_at) VALUES (?, ?, ?, ?, ?)");

            stmt.setString(1, categoryName);
            stmt.setString(2, description);
            stmt.setString(3, status != null && !status.isEmpty() ? status : "Active");
            stmt.setDouble(4, rank);
            stmt.setString(5, LocalDateTime.now().toString());

            int rowsAffected = stmt.executeUpdate();
            log.info("Category added successfully: " + categoryName + ", rows affected: " + rowsAffected);
            return true;

        } catch (Exception e) {
            log.severe("Failed to add category: " + e.getMessage());
            throw new RuntimeException(e);
        }
    }

    public static boolean updateCategory(
            int categoryId, String categoryName, String description, String status, double rank) {
        try {
            Connection conn = DatabaseManager.getConnection();

            PreparedStatement stmt = conn.prepareStatement(
                    "UPDATE categories SET category_name = ?, description = ?, status = ?, rank = ? WHERE category_id = ?");

            stmt.setString(1, categoryName);
            stmt.setString(2, description);
            stmt.setString(3, status != null && !status.isEmpty() ? status : "Active");
            stmt.setDouble(4, rank);
            stmt.setInt(5, categoryId);

            int rowsAffected = stmt.executeUpdate();
            log.info("Category updated successfully: id=" + categoryId + ", rows affected: " + rowsAffected);
            return true;

        } catch (Exception e) {
            log.severe("Failed to update category: " + e.getMessage());
            throw new RuntimeException(e);
        }
    }

    public static boolean deleteCategory(int categoryId) {
        try {
            Connection conn = DatabaseManager.getConnection();

            PreparedStatement stmt = conn.prepareStatement("DELETE FROM categories WHERE category_id = ?");
            stmt.setInt(1, categoryId);

            int rowsAffected = stmt.executeUpdate();
            log.info("Category deleted successfully: id=" + categoryId + ", rows affected: " + rowsAffected);
            return true;

        } catch (Exception e) {
            log.severe("Failed to delete category: " + e.getMessage());
            throw new RuntimeException(e);
        }
    }
}
