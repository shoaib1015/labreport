package labreport.db;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.logging.Logger;
import labreport.logging.AppLogger;

public class SchemaInitializer {

    private static final Logger log = AppLogger.getLogger();

    public static void initialize(Connection connection) throws Exception {
        // Create each table separately to avoid issues with existing databases
        String[][] tables = {
                { "users", "CREATE TABLE IF NOT EXISTS users (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "username TEXT UNIQUE NOT NULL," +
                        "password_hash TEXT NOT NULL," +
                        "role TEXT NOT NULL," +
                        "created_at TEXT DEFAULT CURRENT_TIMESTAMP" +
                        ")" },
                { "patients", "CREATE TABLE IF NOT EXISTS patients (" +
                        "id TEXT PRIMARY KEY," +
                        "name TEXT NOT NULL," +
                        "age INTEGER," +
                        "gender TEXT," +
                        "contact_phone TEXT," +
                        "contact_email TEXT," +
                        "address TEXT," +
                        "referring_doctor_id INTEGER," +
                        "created_by INTEGER NOT NULL," +
                        "created_at TEXT DEFAULT CURRENT_TIMESTAMP," +
                        "updated_at TEXT," +
                        "total_amount NUMERIC DEFAULT 0," +
                        "amount_paid NUMERIC DEFAULT 0," +
                        "amount_due NUMERIC DEFAULT 0," +
                        "payment_remarks TEXT," +
                        "sample TEXT NOT NULL DEFAULT 'IN LAB'" +
                        ")" },
                { "test_order", "CREATE TABLE IF NOT EXISTS test_order (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "patient_id TEXT NOT NULL," +
                        "priority TEXT DEFAULT 'Routine'," +
                        "notes TEXT," +
                        "sample_collected_at TEXT," +
                        "status TEXT DEFAULT 'Pending'," +
                        "created_by INTEGER NOT NULL," +
                        "created_at TEXT DEFAULT CURRENT_TIMESTAMP," +
                        "updated_at TEXT," +
                        "panel_id INTEGER NOT NULL," +
                        "panel_name TEXT NOT NULL," +
                        "total_value INTEGER NOT NULL DEFAULT 0," +
                        "commission_percent REAL NOT NULL CHECK (commission_percent >= 0)," +
                        "commission_amount REAL NOT NULL CHECK (commission_amount >= 0)," +
                        "discount_applied NUMERIC DEFAULT 0," +
                        "price_override NUMERIC," +
                        "FOREIGN KEY(patient_id) REFERENCES patients(id)," +
                        "FOREIGN KEY(panel_id) REFERENCES panels(panel_id)" +
                        ")" },
                { "components", "CREATE TABLE IF NOT EXISTS components (" +
                        "component_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "panel_name TEXT NOT NULL," +
                        "component_name TEXT NOT NULL," +
                        "unit TEXT," +
                        "normal_range TEXT," +
                        "remarks TEXT," +
                        "ageRange TEXT," +
                        "gender TEXT," +
                        "status TEXT DEFAULT 'Active'," +
                        "created_at TEXT DEFAULT (datetime('now'))," +
                        "updated_at TEXT," +
                        "panel_id INTEGER NOT NULL DEFAULT 0," +
                        "FOREIGN KEY(panel_id) REFERENCES panels(panel_id)" +
                        ")" },
                { "component_keywords", "CREATE TABLE IF NOT EXISTS component_keywords (" +
                        "component_id INTEGER NOT NULL," +
                        "keyword TEXT NOT NULL COLLATE NOCASE," +
                        "position INTEGER NOT NULL DEFAULT 0," +
                        "PRIMARY KEY(component_id, keyword)," +
                        "FOREIGN KEY(component_id) REFERENCES components(component_id) ON DELETE CASCADE" +
                        ")" },
                { "reports", "CREATE TABLE IF NOT EXISTS reports (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "patient_id INTEGER," +
                        "report_date TEXT DEFAULT CURRENT_TIMESTAMP" +
                        ")" },
                { "report_results", "CREATE TABLE IF NOT EXISTS report_results (" +
                        "report_id INTEGER," +
                        "test_id INTEGER," +
                        "value TEXT" +
                        ")" },
                { "lab_profile", "CREATE TABLE IF NOT EXISTS lab_profile (" +
                        "lab_id INTEGER PRIMARY KEY," +
                        "lab_name TEXT NOT NULL," +
                        "registration_number TEXT UNIQUE," +
                        "address TEXT," +
                        "contact_number TEXT," +
                        "email TEXT," +
                        "website TEXT," +
                        "director_name TEXT," +
                        "license_number TEXT," +
                        "accreditation TEXT," +
                        "status TEXT DEFAULT 'Active'," +
                        "signature_image BLOB," +
                        "signature_mime_type TEXT," +
                        "logo_image BLOB," +
                        "logo_mime_type TEXT," +
                        "updated_at TEXT DEFAULT (datetime('now'))" +
                        ")" },
                { "categories", "CREATE TABLE IF NOT EXISTS categories (" +
                        "category_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "category_name TEXT NOT NULL UNIQUE," +
                        "description TEXT," +
                        "rank REAL NOT NULL DEFAULT 1000," +
                        "status TEXT DEFAULT 'Active'," +
                        "created_at TEXT DEFAULT CURRENT_TIMESTAMP" +
                        ")" },
                { "referring_doctors", "CREATE TABLE IF NOT EXISTS referring_doctors (" +
                        "doctor_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "full_name	TEXT NOT NULL," +
                        "license_number	TEXT UNIQUE," +
                        "specialization	TEXT," +
                        "clinic_name	TEXT," +
                        "clinic_address	TEXT," +
                        "contact_number	TEXT," +
                        "email	TEXT UNIQUE," +
                        "referral_code	TEXT UNIQUE," +
                        "preferred_contact_method TEXT," +
                        "status	TEXT DEFAULT 'Active'," +
                        "experience_years NUMERIC," +
                        "consultation_hours	TEXT," +
                        "commission_percent REAL NOT NULL CHECK (commission_percent >= 0), " +
                        "remarks TEXT," +
                        "created_at	TEXT" +
                        ")" },
                { "panels", "CREATE TABLE IF NOT EXISTS panels (" +
                        "panel_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "panel_name TEXT NOT NULL," +
                        "category_id INTEGER NOT NULL," +
                        "description TEXT," +
                        "price DECIMAL(10,2)," +
                        "status TEXT DEFAULT 'Active'," +
                        "total_value INTEGER NOT NULL DEFAULT 0," +
                        "category_name TEXT," +
                        "created_at TEXT DEFAULT CURRENT_TIMESTAMP," +
                        "updated_at TEXT" +
                        ")" },
                { "test_order_component", "CREATE TABLE IF NOT EXISTS test_order_component (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "test_order_id INTEGER NOT NULL," +
                        "component_id INTEGER NOT NULL," +
                        "component_name TEXT NOT NULL," +
                        "unit TEXT," +
                        "reference_range TEXT," +
                        "result_value TEXT," +
                        "flag TEXT DEFAULT 'Normal'," +
                        "created_at TEXT DEFAULT (datetime('now'))," +
                        "updated_at TEXT," +
                        "FOREIGN KEY(test_order_id) REFERENCES test_order(id)," +
                        "FOREIGN KEY(component_id) REFERENCES components(component_id)" +
                        ")"
                }
        };

        createTables(connection, tables);
        ensureRequiredColumns(connection);
        migratePatientDobToAge(connection);
    }

    private static final java.util.Map<String, String[]> REQUIRED_COLUMNS = new java.util.HashMap<>();
    static {
        REQUIRED_COLUMNS.put("test_order", new String[] {
                "status TEXT DEFAULT 'Pending'",
                "panel_id INTEGER NOT NULL DEFAULT 0",
                "panel_name TEXT NOT NULL DEFAULT ''",
                "commission_percent REAL NOT NULL DEFAULT 0",
                "commission_amount REAL NOT NULL DEFAULT 0",
                "updated_at TEXT",
                "discount_applied NUMERIC DEFAULT 0",
                "price_override NUMERIC"
        });
        REQUIRED_COLUMNS.put("patients", new String[] {
                "age INTEGER",
                "referring_doctor_name TEXT",
                "total_amount NUMERIC DEFAULT 0",
                "amount_paid NUMERIC DEFAULT 0",
                "amount_due NUMERIC DEFAULT 0",
                "payment_remarks TEXT",
                "sample TEXT NOT NULL DEFAULT 'IN LAB'"
        });
        REQUIRED_COLUMNS.put("referring_doctors", new String[] {
                "commission_percent REAL NOT NULL DEFAULT 0"
        });
        REQUIRED_COLUMNS.put("components", new String[] {
                "formula TEXT"
        });
        REQUIRED_COLUMNS.put("lab_profile", new String[] {
                "signature_image BLOB",
                "signature_mime_type TEXT",
                "logo_image BLOB",
                "logo_mime_type TEXT"
        });
        REQUIRED_COLUMNS.put("categories", new String[] {
                "rank REAL NOT NULL DEFAULT 1000"
        });
    }

    private static void createTables(Connection connection, String[][] tables) {
        for (String[] table : tables) {
            try (Statement stmt = connection.createStatement()) {
                stmt.execute(table[1]);
                log.info("Table '" + table[0] + "' created or already exists");
            } catch (Exception e) {
                // Log but continue - table might already exist
                log.warning("Could not create table '" + table[0] + "': " + e.getMessage());
            }
        }
    }

    private static void ensureRequiredColumns(Connection connection) {
        for (java.util.Map.Entry<String, String[]> entry : REQUIRED_COLUMNS.entrySet()) {
            String tableName = entry.getKey();
            for (String columnDefinition : entry.getValue()) {
                ensureColumnExists(connection, tableName, columnDefinition);
            }
        }
    }

    private static void ensureColumnExists(Connection connection, String tableName, String columnDefinition) {
        String columnName = columnDefinition.split(" ", 2)[0];
        if (!columnExists(connection, tableName, columnName)) {
            try (Statement stmt = connection.createStatement()) {
                stmt.execute("ALTER TABLE " + tableName + " ADD COLUMN " + columnDefinition);
                log.info("Added missing column '" + columnName + "' to table '" + tableName + "'");
            } catch (Exception e) {
                log.warning(
                        "Could not add column '" + columnName + "' to table '" + tableName + "': " + e.getMessage());
            }
        }
    }

    private static boolean columnExists(Connection connection, String tableName, String columnName) {
        try (Statement stmt = connection.createStatement();
                ResultSet rs = stmt.executeQuery("PRAGMA table_info(" + tableName + ")")) {
            while (rs.next()) {
                if (columnName.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
        } catch (Exception e) {
            log.warning("Could not verify column '" + columnName + "' on table '" + tableName + "': " + e.getMessage());
        }
        return false;
    }

    private static void migratePatientDobToAge(Connection connection) {
        if (!columnExists(connection, "patients", "dob")) {
            return;
        }
        try (Statement stmt = connection.createStatement()) {
            stmt.executeUpdate(
                    "UPDATE patients SET age = CAST((julianday('now') - julianday(dob)) / 365.25 AS INTEGER) "
                    + "WHERE (age IS NULL OR age = '') AND dob IS NOT NULL AND dob <> ''");
        } catch (Exception e) {
            log.warning("Could not migrate patient DOB values to age: " + e.getMessage());
        }
    }
}
