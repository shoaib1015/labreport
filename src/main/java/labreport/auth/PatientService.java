package labreport.auth;

import labreport.auth.TestOrderComponentService;
import labreport.db.DatabaseManager;
import labreport.logging.AppLogger;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public class PatientService {

    private static final Logger log = AppLogger.getLogger();
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@(.+)$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\d{10}$");
    private static final DateTimeFormatter UTC_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
            .withZone(ZoneOffset.UTC);

    public static class ValidationResult {
        public boolean valid;
        public List<String> errors;

        public ValidationResult() {
            this.errors = new ArrayList<>();
            this.valid = true;
        }

        public void addError(String error) {
            this.valid = false;
            this.errors.add(error);
        }
    }

    public static class CreatePatientRequest {
        public String name;
        public String age;
        public String gender;
        public String contact_phone;
        public String contact_email;
        public String address;
        public String sample;
        public Integer referring_doctor_id;
        public String referring_doctor_name;
        public Integer created_by;
        public List<PanelOrder> order_panels;
        public String priority;
        public String notes;
        public Double commission_percent;
        public Double commission_amount;
        public Double amount_paid; // New field
        public String patient_serial;
        public String id; // Custom patient ID to be generated
    }

    public static class PanelOrder {
        public Integer panelId;
        public Double commissionPercent;
        public Integer totalValue;
        public Double discount_applied; // New field
        public Double price;
    }

    public static class CreatePatientResponse {
        public ValidationResult validationResult;
        public String sqlTransaction;
        public Map<String, Object> createdObjects;
    }

    public static CreatePatientResponse createPatient(CreatePatientRequest request) {
        CreatePatientResponse response = new CreatePatientResponse();
        normalizePatientName(request);
        response.validationResult = validateRequest(request);
        response.createdObjects = new HashMap<>();

        log.info("Creating patient: " + request.name);
        log.info("Request data: " + request.toString());
        log.info("Validation result: " + response.validationResult.valid);

        if (!response.validationResult.valid) {
            log.warning("Validation errors: " + response.validationResult.errors);
            return response;
        }

        // Generate SQL transaction and created objects
        response.sqlTransaction = generateSQLTransaction(request);
        log.info("Generated SQL transaction:\n" + response.sqlTransaction);

        // Execute the transaction
        try {
            log.info("Executing database transaction for patient: " + request.name);
            executeTransaction(request);
            response.createdObjects = generateCreatedObjects(request);
            log.info("Patient and test orders successfully inserted into database");
        } catch (Exception e) {
            log.severe("Failed to create patient: " + e.getMessage());
            e.printStackTrace();
            response.validationResult.addError(e instanceof PatientSerialException
                    ? e.getMessage()
                    : "Database error: " + e.getMessage());
            response.validationResult.valid = false;
        }

        return response;
    }

    public static CreatePatientResponse updatePatient(String patientId, CreatePatientRequest request) {
        CreatePatientResponse response = new CreatePatientResponse();
        normalizePatientName(request);
        response.validationResult = validateRequest(request);
        response.createdObjects = new HashMap<>();

        log.info("Updating patient: " + patientId + " - " + request.name);
        log.info("Validation result: " + response.validationResult.valid);

        if (!response.validationResult.valid) {
            log.warning("Validation errors: " + response.validationResult.errors);
            return response;
        }

        // Execute the update
        try {
            log.info("Executing database update for patient: " + patientId);
            executeUpdate(patientId, request);
            log.info("Patient successfully updated in database");

            // Return updated patient data
            Map<String, Object> patient = new HashMap<>();
            patient.put("id", patientId);
            patient.put("name", request.name);
            patient.put("age", request.age);
            patient.put("gender", request.gender);
            patient.put("contact_phone", request.contact_phone);
            patient.put("contact_email", request.contact_email);
            patient.put("address", request.address);
            patient.put("sample", request.sample != null ? normalizeSample(request.sample) : null);
            patient.put("referring_doctor_id", request.referring_doctor_id);
            patient.put("referring_doctor_name", request.referring_doctor_name);
            patient.put("created_by", request.created_by);
            response.createdObjects.put("patient", patient);
        } catch (Exception e) {
            log.severe("Failed to update patient: " + e.getMessage());
            e.printStackTrace();
            response.validationResult.addError("Database error: " + e.getMessage());
            response.validationResult.valid = false;
        }

        return response;
    }

    private static void executeUpdate(String patientId, CreatePatientRequest request) throws SQLException {
        Connection conn = DatabaseManager.getConnection();
        String utcNow = ZonedDateTime.now(ZoneOffset.UTC).format(UTC_FORMATTER);

        log.info("===== START PATIENT UPDATE TRANSACTION =====");
        log.info("request: " + request.order_panels);

        try {
            conn.setAutoCommit(false);
            log.info("Autocommit disabled successfully");

            // Update patient record
            log.info("Preparing patient UPDATE statement");
            String patientSql = "UPDATE patients SET name = ?, age = ?, gender = ?, contact_phone = ?, contact_email = ?, address = ?, referring_doctor_id = ?, referring_doctor_name = CASE WHEN ? IS NOT NULL THEN NULL ELSE COALESCE(?, referring_doctor_name) END, amount_paid = ?, updated_at = ?, sample = COALESCE(NULLIF(?, ''), sample) "
                    +
                    "WHERE id = ?";

            try (PreparedStatement pstmt = conn.prepareStatement(patientSql)) {
                log.info("Setting patient update parameters:");
                log.info("  [1] name: " + request.name);
                pstmt.setString(1, request.name);

                log.info("  [2] age: " + request.age);
                pstmt.setString(2, request.age);

                log.info("  [3] gender: " + request.gender);
                pstmt.setString(3, request.gender);

                String normalizedPhone = normalizePhone(request.contact_phone);
                log.info("  [4] contact_phone (normalized): " + normalizedPhone);
                pstmt.setString(4, normalizedPhone);

                log.info("  [5] contact_email: " + request.contact_email);
                pstmt.setString(5, request.contact_email);

                log.info("  [6] address: " + request.address);
                pstmt.setString(6, request.address);

                log.info("  [7] referring_doctor_id: " + request.referring_doctor_id);
                pstmt.setObject(7, request.referring_doctor_id);

                String freeTextDoctor = request.referring_doctor_name != null
                        ? request.referring_doctor_name.trim()
                        : null;
                pstmt.setObject(8, request.referring_doctor_id);
                pstmt.setString(9, freeTextDoctor != null && !freeTextDoctor.isEmpty() ? freeTextDoctor : null);

                log.info("  [8] amount_paid: " + request.amount_paid);
                pstmt.setDouble(10, request.amount_paid);

                log.info("  [9] updated_at: " + utcNow);
                pstmt.setString(11, utcNow);

                pstmt.setString(12, request.sample != null && !request.sample.trim().isEmpty()
                        ? normalizeSample(request.sample)
                        : null);

                log.info("  [10] patient id: " + patientId);
                pstmt.setString(13, patientId);

                log.info("Executing patient UPDATE...");
                int rowsAffected = pstmt.executeUpdate();
                log.info("Patient UPDATE rows affected: " + rowsAffected);
            }

            // Reconcile test orders: this supports adding, modifying, and removing any combination.
            if (request.order_panels != null) {
                Set<Integer> requestedPanels = new HashSet<>();
                for (PanelOrder panelOrder : request.order_panels) {
                    if (panelOrder.panelId != null && panelOrder.panelId > 0) {
                        requestedPanels.add(panelOrder.panelId);
                    }
                }

                Set<Integer> existingPanels = new HashSet<>();
                try (PreparedStatement existingStmt = conn.prepareStatement(
                        "SELECT panel_id FROM test_order WHERE patient_id = ?")) {
                    existingStmt.setString(1, patientId);
                    try (ResultSet rs = existingStmt.executeQuery()) {
                        while (rs.next()) {
                            existingPanels.add(rs.getInt("panel_id"));
                        }
                    }
                }

                for (Integer panelId : existingPanels) {
                    if (!requestedPanels.contains(panelId)) {
                        try (PreparedStatement deleteComponents = conn.prepareStatement(
                                "DELETE FROM test_order_component WHERE test_order_id IN "
                                        + "(SELECT id FROM test_order WHERE patient_id = ? AND panel_id = ?)")) {
                            deleteComponents.setString(1, patientId);
                            deleteComponents.setInt(2, panelId);
                            deleteComponents.executeUpdate();
                        }
                        try (PreparedStatement deleteOrder = conn.prepareStatement(
                                "DELETE FROM test_order WHERE patient_id = ? AND panel_id = ?")) {
                            deleteOrder.setString(1, patientId);
                            deleteOrder.setInt(2, panelId);
                            deleteOrder.executeUpdate();
                        }
                    }
                }

                String priority = request.priority != null && !request.priority.isEmpty()
                        ? request.priority
                        : "Routine";
                String updateOrderSql = "UPDATE test_order SET priority = ?, notes = ?, commission_percent = ?, "
                        + "commission_amount = (COALESCE(?, price_override, "
                        + "(SELECT price FROM panels WHERE panel_id = ?)) * ? / 100.0), "
                        + "price_override = COALESCE(?, price_override), discount_applied = ?, updated_at = ? "
                        + "WHERE patient_id = ? AND panel_id = ?";
                try (PreparedStatement updateOrderStmt = conn.prepareStatement(updateOrderSql)) {
                    for (PanelOrder panelOrder : request.order_panels) {
                        if (panelOrder.panelId == null || panelOrder.panelId <= 0) {
                            continue;
                        }
                        int panelId = panelOrder.panelId;
                        double commissionPercent = panelOrder.commissionPercent != null ? panelOrder.commissionPercent
                                : (request.commission_percent != null ? request.commission_percent : 0.0);

                        updateOrderStmt.setString(1, priority);
                        updateOrderStmt.setString(2, request.notes);
                        updateOrderStmt.setDouble(3, commissionPercent);
                        updateOrderStmt.setObject(4, panelOrder.price);
                        updateOrderStmt.setInt(5, panelId);
                        updateOrderStmt.setDouble(6, commissionPercent);
                        updateOrderStmt.setObject(7, panelOrder.price);
                        updateOrderStmt.setDouble(8,
                                panelOrder.discount_applied != null ? panelOrder.discount_applied : 0.0);
                        updateOrderStmt.setString(9, utcNow);
                        updateOrderStmt.setString(10, patientId);
                        updateOrderStmt.setInt(11, panelId);

                        int updated = updateOrderStmt.executeUpdate();
                        if (updated == 0 && !existingPanels.contains(panelId)) {
                            String panelName = null;
                            try (PreparedStatement panelStmt = conn.prepareStatement(
                                    "SELECT panel_name FROM panels WHERE panel_id = ?")) {
                                panelStmt.setInt(1, panelId);
                                try (ResultSet panelRs = panelStmt.executeQuery()) {
                                    if (panelRs.next()) {
                                        panelName = panelRs.getString("panel_name");
                                    }
                                }
                            }
                            if (panelName == null) {
                                throw new SQLException("Invalid panel_id: " + panelId);
                            }

                            String insertOrderSql = "INSERT INTO test_order "
                                    + "(patient_id, priority, notes, created_by, created_at, panel_id, panel_name, "
                                    + "commission_percent, commission_amount, discount_applied, price_override) "
                                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, "
                                    + "(COALESCE(?, (SELECT price FROM panels WHERE panel_id = ?)) * ? / 100.0), ?, ?)";
                            try (PreparedStatement insertStmt = conn.prepareStatement(insertOrderSql)) {
                                insertStmt.setString(1, patientId);
                                insertStmt.setString(2, priority);
                                insertStmt.setString(3, request.notes);
                                insertStmt.setInt(4, request.created_by != null ? request.created_by : 1);
                                insertStmt.setString(5, utcNow);
                                insertStmt.setInt(6, panelId);
                                insertStmt.setString(7, panelName);
                                insertStmt.setDouble(8, commissionPercent);
                                insertStmt.setObject(9, panelOrder.price);
                                insertStmt.setInt(10, panelId);
                                insertStmt.setDouble(11, commissionPercent);
                                insertStmt.setDouble(12,
                                        panelOrder.discount_applied != null ? panelOrder.discount_applied : 0.0);
                                insertStmt.setObject(13, panelOrder.price);
                                insertStmt.executeUpdate();
                            }

                            try (PreparedStatement idStmt = conn.prepareStatement(
                                    "SELECT last_insert_rowid() AS id");
                                    ResultSet idRs = idStmt.executeQuery()) {
                                if (idRs.next()) {
                                    int testOrderId = idRs.getInt("id");
                                    try {
                                        int numericPatientId = Integer.parseInt(patientId);
                                        TestOrderComponentService.insertTestOrderComponents(
                                                testOrderId,
                                                numericPatientId,
                                                panelName,
                                                panelId,
                                                calculateAgeGroup(request.age),
                                                request.gender != null ? request.gender : "Other");
                                    } catch (NumberFormatException ignored) {
                                        log.warning("Could not insert test order components for non-numeric patient id "
                                                + patientId);
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Keep stored test details in sync with the master component catalog.
            try (PreparedStatement refreshComponents = conn.prepareStatement(
                    "UPDATE test_order_component SET "
                    + "unit = COALESCE((SELECT c.unit FROM components c WHERE c.component_id = test_order_component.component_id), unit), "
                    + "reference_range = COALESCE((SELECT c.normal_range FROM components c WHERE c.component_id = test_order_component.component_id), reference_range), "
                    + "updated_at = ? "
                    + "WHERE test_order_id IN (SELECT id FROM test_order WHERE patient_id = ?)")) {
                refreshComponents.setString(1, utcNow);
                refreshComponents.setString(2, patientId);
                refreshComponents.executeUpdate();
            }

            // Recalculate billing
            recalculatePatientBilling(conn, patientId, request.amount_paid != null ? request.amount_paid : 0.0);

            log.info("Committing transaction...");
            conn.commit();
            log.info("Transaction committed successfully");
            log.info("===== PATIENT UPDATE TRANSACTION COMPLETED SUCCESSFULLY =====");
        } catch (SQLException e) {
            log.severe("SQL Exception during transaction: " + e.getMessage());
            log.severe("SQL State: " + e.getSQLState());
            log.severe("Error Code: " + e.getErrorCode());
            e.printStackTrace();

            log.info("Rolling back transaction...");
            try {
                conn.rollback();
                log.info("Rollback completed");
            } catch (SQLException rollbackEx) {
                log.severe("Error during rollback: " + rollbackEx.getMessage());
            }

            throw e;
        } finally {
            log.info("Setting autocommit back to true");
            try {
                conn.setAutoCommit(true);
                log.info("Autocommit re-enabled");
            } catch (SQLException ex) {
                log.severe("Error resetting autocommit: " + ex.getMessage());
            }
            log.info("===== END PATIENT UPDATE TRANSACTION =====");
        }
    }

    private static ValidationResult validateRequest(CreatePatientRequest request) {
        ValidationResult result = new ValidationResult();

        // Required fields
        if (request.name == null || request.name.trim().isEmpty()) {
            result.addError("Name is required");
        }

        if (request.created_by == null) {
            result.addError("Created_by (user id) is required");
        }

        // Optional but validated fields
        if (request.age != null && !request.age.isEmpty()) {
            try {
                int age = Integer.parseInt(request.age);
                if (age < 0 || age > 150) {
                    result.addError("Age must be between 0 and 150");
                }
            } catch (NumberFormatException e) {
                result.addError("Age must be a number");
            }
        }

        if (request.gender != null && !request.gender.isEmpty()) {
            if (!isValidGender(request.gender)) {
                result.addError("Gender must be 'Male', 'Female', or 'Other'");
            }
        }

        if (request.sample != null && !request.sample.trim().isEmpty()
                && !isValidSample(normalizeSample(request.sample))) {
            result.addError("Sample must be 'IN LAB' or 'OUT LAB'");
        }

        if (request.contact_phone != null && !request.contact_phone.isEmpty()) {
            if (!isValidPhone(request.contact_phone)) {
                result.addError("Phone must be 10 digits");
            }
        }

        if (request.contact_email != null && !request.contact_email.isEmpty()) {
            if (!isValidEmail(request.contact_email)) {
                result.addError("Email format is invalid");
            }
        }

        if (request.patient_serial != null && !request.patient_serial.trim().isEmpty()) {
            try {
                if (Integer.parseInt(request.patient_serial.trim()) <= 0) {
                    result.addError("Patient serial must be a positive whole number");
                }
            } catch (NumberFormatException e) {
                result.addError("Patient serial must be a positive whole number");
            }
        }

        if (request.priority != null && !request.priority.isEmpty()) {
            if (!isValidPriority(request.priority)) {
                result.addError("Priority must be 'Routine' or 'Urgent'");
            }
        }

        if (request.order_panels != null) {
            for (PanelOrder panelOrder : request.order_panels) {
                if (panelOrder.price != null && (Double.isNaN(panelOrder.price)
                        || Double.isInfinite(panelOrder.price) || panelOrder.price < 0)) {
                    result.addError("Test prices must be non-negative numbers");
                }
                if (panelOrder.discount_applied != null && (Double.isNaN(panelOrder.discount_applied)
                        || Double.isInfinite(panelOrder.discount_applied) || panelOrder.discount_applied < 0
                        || panelOrder.discount_applied > 100)) {
                    result.addError("Test discounts must be between 0 and 100");
                }
            }
        }

        return result;
    }

    private static void normalizePatientName(CreatePatientRequest request) {
        if (request.name != null) {
            request.name = request.name.toUpperCase(Locale.ROOT);
        }
    }

    private static boolean isValidGender(String gender) {
        return gender.equals("Male") || gender.equals("Female") || gender.equals("Other");
    }

    private static boolean isValidPhone(String phone) {
        return PHONE_PATTERN.matcher(phone).matches();
    }

    private static boolean isValidEmail(String email) {
        return EMAIL_PATTERN.matcher(email).matches();
    }

    private static boolean isValidPriority(String priority) {
        return priority.equals("Routine") || priority.equals("Urgent");
    }

    private static boolean isValidSample(String sample) {
        return "IN LAB".equals(sample) || "OUT LAB".equals(sample);
    }

    private static String normalizeSample(String sample) {
        return sample == null || sample.trim().isEmpty() ? "IN LAB" : sample.trim().toUpperCase(Locale.ROOT);
    }

    private static String calculateAgeGroup(String age) {
        try {
            if (age == null || age.isEmpty()) {
                return "0";
            }
            return String.valueOf(Integer.parseInt(age));
        } catch (Exception e) {
            log.warning("Failed to parse patient age '" + age + "': " + e.getMessage());
            return "0";
        }
    }

    private static String generateSQLTransaction(CreatePatientRequest request) {
        StringBuilder sql = new StringBuilder();
        String utcNow = ZonedDateTime.now(ZoneOffset.UTC).format(UTC_FORMATTER);

        sql.append("BEGIN;\n");
        sql.append("-- Insert patient record\n");
        sql.append(
                "INSERT INTO patients (name, age, gender, contact_phone, contact_email, address, referring_doctor_id, referring_doctor_name, created_by, created_at, sample)\n");
        sql.append("VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);\n");
        sql.append(
                "-- Placeholders: (1:name, 2:age, 3:gender, 4:contact_phone, 5:contact_email, 6:address, 7:referring_doctor_id, 8:referring_doctor_name, 9:created_by, 10:created_at, 11:sample)\n");

        if (request.order_panels != null && !request.order_panels.isEmpty()) {
            log.info("Generating SQL for test order insertion with " + request.order_panels.size() + " panels");
            sql.append("\n-- Insert test order for the created patient\n");
            sql.append(
                    "INSERT INTO test_order (patient_id, priority, notes, created_by, created_at, panel_id, panel_name, commission_percent, commission_amount, total_value)\n"
                            +
                            "VALUES ((SELECT last_insert_rowid()), ?, ?, ?, ?, ?, ?, ?, ?, ?);\n");
            sql.append(
                    "-- Placeholders: (12:priority, 13:notes, 14:created_by, 15:created_at, 16:panel_id, 17:panel_name, 18:commission_percent, 19:commission_amount, 20:total_value)\n");
        }
        log.info(sql.toString());
        sql.append("COMMIT;");
        log.info("Generated sql" + sql.toString());
        return sql.toString();
    }

    private static Map<String, Object> generateCreatedObjects(CreatePatientRequest request) {
        String utcNow = ZonedDateTime.now(ZoneOffset.UTC).format(UTC_FORMATTER);
        Map<String, Object> objects = new HashMap<>();

        // Patient object
        Map<String, Object> patient = new HashMap<>();
        patient.put("id", request.id);
        patient.put("name", request.name);
        patient.put("age", request.age);
        patient.put("gender", request.gender);
        patient.put("contact_phone", normalizePhone(request.contact_phone));
        patient.put("contact_email", request.contact_email);
        patient.put("address", request.address);
        patient.put("sample", normalizeSample(request.sample));
        patient.put("referring_doctor_id", request.referring_doctor_id);
        patient.put("referring_doctor_name", request.referring_doctor_name);
        patient.put("created_by", request.created_by);
        patient.put("created_at", utcNow);

        objects.put("patient", patient);

        // Test orders
        if (request.order_panels != null && !request.order_panels.isEmpty()) {
            List<Map<String, Object>> testOrders = new ArrayList<>();
            Map<String, Object> testOrder = new HashMap<>();
            testOrder.put("id", "[GENERATED_ID]");
            testOrder.put("patient_id", request.id);
            testOrder.put("priority", request.priority != null ? request.priority : "Routine");
            testOrder.put("notes", request.notes);
            testOrder.put("created_by", request.created_by);
            testOrder.put("created_at", utcNow);

            List<Map<String, Object>> panels = new ArrayList<>();
            for (PanelOrder panelOrder : request.order_panels) {
                Map<String, Object> panel = new HashMap<>();
                panel.put("panel_id", panelOrder.panelId);
                panel.put("commission_percent", panelOrder.commissionPercent != null ? panelOrder.commissionPercent
                        : request.commission_percent);
                panel.put("total_value", panelOrder.totalValue != null ? panelOrder.totalValue : 0);
                panel.put("created_at", utcNow);
                panels.add(panel);
            }
            testOrder.put("panels", panels);
            testOrders.add(testOrder);

            objects.put("testOrders", testOrders);
        }

        return objects;
    }

    private static String normalizePhone(String phone) {
        if (phone == null || phone.isEmpty()) {
            return null;
        }
        // Normalize to E.164 format: +91XXXXXXXXXX (assuming India)
        phone = phone.replaceAll("[^0-9]", "");
        if (phone.length() == 10) {
            return "+91" + phone;
        }
        return phone;
    }

    private static void executeTransaction(CreatePatientRequest request) throws SQLException {
        Connection conn = DatabaseManager.getConnection();
        String utcNow = ZonedDateTime.now(ZoneOffset.UTC).format(UTC_FORMATTER);
        int patientId = 0;
        int orderId = 0;
        if (request.referring_doctor_name != null) {
            request.referring_doctor_name = request.referring_doctor_name.trim();
            if (request.referring_doctor_name.isEmpty()) {
                request.referring_doctor_name = null;
            }
        }

        log.info("===== START PATIENT CREATION TRANSACTION =====");
        log.info("Connection valid: " + (conn != null && !conn.isClosed()));

        try {
            log.info("Setting autocommit to false");
            conn.setAutoCommit(false);
            log.info("Autocommit disabled successfully");

            // Insert patient
            log.info("Preparing patient INSERT statement");

            String idPrefix = currentPatientIdPrefix();
            boolean manualSerial = request.patient_serial != null && !request.patient_serial.trim().isEmpty();
            int serial = manualSerial
                    ? Integer.parseInt(request.patient_serial.trim())
                    : findNextPatientSerial(conn, idPrefix);
            String customId = idPrefix + serial;
            request.id = customId;
            if (patientIdExists(conn, customId)) {
                throw new PatientIdConflictException(customId);
            }
            log.info("Generated custom patient ID: " + customId);

            String patientSql = "INSERT INTO patients (id, name, age, gender, contact_phone, contact_email, address, referring_doctor_id, referring_doctor_name, created_by, created_at, sample) "
                    +
                    "VALUES (?,?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (PreparedStatement pstmt = conn.prepareStatement(patientSql)) {
                log.info("Setting patient parameters:");

                pstmt.setString(1, customId);
                log.info("  [1] name: " + request.name);
                pstmt.setString(2, request.name);

                log.info("  [2] age: " + request.age);
                pstmt.setString(3, request.age);

                log.info("  [3] gender: " + request.gender);
                pstmt.setString(4, request.gender);

                String normalizedPhone = normalizePhone(request.contact_phone);
                log.info("  [4] contact_phone (normalized): " + normalizedPhone);
                pstmt.setString(5, normalizedPhone);

                log.info("  [5] contact_email: " + request.contact_email);
                pstmt.setString(6, request.contact_email);

                log.info("  [6] address: " + request.address);
                pstmt.setString(7, request.address);

                log.info("  [7] referring_doctor_id: " + request.referring_doctor_id);
                pstmt.setObject(8, request.referring_doctor_id);

                log.info("  [8] referring_doctor_name: " + request.referring_doctor_name);
                String referringDoctorName = request.referring_doctor_name != null
                        ? request.referring_doctor_name.trim()
                        : null;
                pstmt.setString(9, referringDoctorName != null && !referringDoctorName.isEmpty()
                        ? referringDoctorName
                        : null);

                log.info("  [9] created_by: " + request.created_by);
                pstmt.setInt(10, request.created_by);

                log.info("  [10] created_at: " + utcNow);
                pstmt.setString(11, utcNow);

                pstmt.setString(12, normalizeSample(request.sample));

                log.info("Executing patient INSERT...");
                int patientRowsAffected = pstmt.executeUpdate();
                log.info("Patient INSERT rows affected: " + patientRowsAffected);
            }

            // Get the last inserted patient ID
            log.info("Retrieving last inserted patient ID");
            String getIdSql = "SELECT last_insert_rowid() as id";
            try (PreparedStatement stmt = conn.prepareStatement(getIdSql)) {
                ResultSet rs = stmt.executeQuery();
                if (rs.next()) {
                    patientId = rs.getInt("id");
                    log.info("Retrieved patient ID: " + patientId);
                } else {
                    log.warning("Failed to retrieve patient ID from last_insert_rowid()");
                }
            }

            // Verify patient was inserted
            if (patientId <= 0) {
                log.warning(
                        "CRITICAL: Patient ID is invalid (patientId=" + patientId + "). Insertion may have failed.");
            } else {
                log.info("Patient insertion verified with ID: " + patientId);
            }

            // Insert test order if panels are provided
            if (request.order_panels != null && !request.order_panels.isEmpty()) {
                log.info("Panel list provided with " + request.order_panels.size() + " panels");

                if (patientId > 0) {
                    // Fetch panel information for all provided panel IDs
                    Map<Integer, String> panelMap = new HashMap<>();

                    log.info("Fetching panel information for panel IDs: " + request.order_panels.toString());
                    StringBuilder panelQueryBuilder = new StringBuilder(
                            "SELECT panel_id, panel_name FROM panels WHERE panel_id IN (");
                    for (int i = 0; i < request.order_panels.size(); i++) {
                        if (i > 0)
                            panelQueryBuilder.append(", ");
                        panelQueryBuilder.append("?");
                    }
                    panelQueryBuilder.append(")");

                    try (PreparedStatement panelFetchStmt = conn.prepareStatement(panelQueryBuilder.toString())) {
                        // Set all panel IDs in the WHERE IN clause
                        for (int i = 0; i < request.order_panels.size(); i++) {
                            panelFetchStmt.setInt(i + 1, request.order_panels.get(i).panelId);
                            log.info("Panel fetch query parameter [" + (i + 1) + "]: "
                                    + request.order_panels.get(i).panelId);
                        }

                        ResultSet rs = panelFetchStmt.executeQuery();
                        while (rs.next()) {
                            panelMap.put(rs.getInt("panel_id"), rs.getString("panel_name"));
                            log.info("Fetched panel: id=" + rs.getInt("panel_id") + ", name="
                                    + rs.getString("panel_name"));
                        }
                    }

                    // Create ONE test_order for EACH selected panel and INSERT COMPONENTS
                    log.info("Preparing test order INSERT statement - will create " + request.order_panels.size()
                            + " orders (one per panel)");
                    String orderSql = "INSERT INTO test_order (patient_id, priority, notes, created_by, created_at, panel_id, panel_name, commission_percent, commission_amount, discount_applied, price_override) "
                            +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, (COALESCE(?, (SELECT price FROM panels WHERE panel_id = ?)) * ? / 100.0), ?, ?)";

                    try (PreparedStatement orderStmt = conn.prepareStatement(orderSql)) {
                        String priority = request.priority != null ? request.priority : "Routine";

                        // Calculate age group from the stored patient age
                        String ageGroup = calculateAgeGroup(request.age);
                        String gender = request.gender != null ? request.gender : "Other";

                        int panelCount = 0;
                        for (PanelOrder panelOrder : request.order_panels) {
                            int panelId = panelOrder.panelId != null ? panelOrder.panelId : 0;
                            double commissionPercent = panelOrder.commissionPercent != null
                                    ? panelOrder.commissionPercent
                                    : (request.commission_percent != null ? request.commission_percent : 0.0);
                            panelCount++;
                            log.info("Creating test order " + panelCount + " for panel_id=" + panelId
                                    + " commission_percent=" + commissionPercent);

                            log.info("Setting test order parameters:");
                            log.info("  [1] patient_id: " + patientId);
                            orderStmt.setString(1, customId);

                            log.info("  [2] priority: " + priority);
                            orderStmt.setString(2, priority);

                            log.info("  [3] notes: " + request.notes);
                            orderStmt.setString(3, request.notes);

                            log.info("  [4] created_by: " + request.created_by);
                            orderStmt.setInt(4, request.created_by);

                            log.info("  [5] created_at: " + utcNow);
                            orderStmt.setString(5, utcNow);

                            log.info("  [6] panel_id: " + panelId);
                            orderStmt.setInt(6, panelId);

                            String panelName = panelMap.get(panelId);
                            log.info("  [7] panel_name: " + panelName);
                            orderStmt.setString(7, panelName);

                            orderStmt.setDouble(8, commissionPercent);
                            orderStmt.setObject(9, panelOrder.price);
                            orderStmt.setInt(10, panelId);
                            orderStmt.setDouble(11, commissionPercent);
                            orderStmt.setDouble(12,
                                    panelOrder.discount_applied != null ? panelOrder.discount_applied : 0.0);
                            orderStmt.setObject(13, panelOrder.price);
                            // Execute individual insert
                            log.info(orderStmt.toString());
                            int rowsInserted = orderStmt.executeUpdate();
                            log.info("Test order insert result: " + rowsInserted);

                            // Get the generated test_order ID using SQLite's last_insert_rowid()
                            int testOrderId = 0;
                            try (PreparedStatement getIdStmt = conn
                                    .prepareStatement("SELECT last_insert_rowid() as id")) {
                                ResultSet rs = getIdStmt.executeQuery();
                                if (rs.next()) {
                                    testOrderId = rs.getInt("id");
                                    log.info("Generated test_order ID: " + testOrderId);
                                }
                            }

                            // NOW INSERT COMPONENTS for this test order
                            if (testOrderId > 0) {
                                try {
                                    log.info("Inserting components for test_order_id=" + testOrderId +
                                            " (panel=" + panelName + ", ageGroup=" + ageGroup + ", gender=" + gender
                                            + ")");

                                    int componentsInserted = TestOrderComponentService.insertTestOrderComponents(
                                            testOrderId,
                                            patientId,
                                            panelName,
                                            panelId,
                                            ageGroup,
                                            gender);

                                    log.info("Successfully inserted " + componentsInserted
                                            + " components for test_order_id=" + testOrderId);
                                } catch (Exception componentEx) {
                                    log.severe("Failed to insert components for test_order_id=" + testOrderId + ": "
                                            + componentEx.getMessage());
                                    log.warning("Continuing with next test order despite component insertion failure");
                                    // Continue with next panel instead of failing
                                }
                            } else {
                                log.warning("Could not retrieve generated test_order ID");
                            }
                        }

                        log.info("Completed insertion of " + panelCount + " test orders with components");
                    }
                } else {
                    log.warning("Patient ID is invalid (patientId=" + patientId + "). Test order insertion skipped.");
                }
            } else {
                log.info("No panels provided. Test order creation skipped.");
            }

            // Recalculate billing
            recalculatePatientBilling(conn, customId, request.amount_paid != null ? request.amount_paid : 0.0);

            log.info("Committing transaction...");
            conn.commit();
            log.info("Transaction committed successfully");
            log.info("===== PATIENT CREATION TRANSACTION COMPLETED SUCCESSFULLY =====");
        } catch (SQLException e) {
            boolean patientIdConflict = e instanceof PatientIdConflictException || isPatientIdConstraintViolation(e);
            log.severe("SQL Exception during transaction: " + e.getMessage());
            log.severe("SQL State: " + e.getSQLState());
            log.severe("Error Code: " + e.getErrorCode());
            e.printStackTrace();

            log.info("Rolling back transaction...");
            try {
                conn.rollback();
                log.info("Rollback completed");
            } catch (SQLException rollbackEx) {
                log.severe("Error during rollback: " + rollbackEx.getMessage());
            }

            if (patientIdConflict) {
                throw new PatientIdConflictException(request.id);
            }
            throw e;
        } finally {
            log.info("Setting autocommit back to true");
            try {
                conn.setAutoCommit(true);
                log.info("Autocommit re-enabled");
            } catch (SQLException ex) {
                log.severe("Error resetting autocommit: " + ex.getMessage());
            }
            log.info("===== END PATIENT CREATION TRANSACTION =====");
        }
    }

    private static int findNextPatientSerial(Connection conn, String idPrefix) throws SQLException {
        int maxSerial = 0;
        try (PreparedStatement stmt = conn.prepareStatement("SELECT id FROM patients WHERE id LIKE ?")) {
            stmt.setString(1, idPrefix + "%");
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String existingId = rs.getString("id");
                    try {
                        maxSerial = Math.max(maxSerial,
                                Integer.parseInt(existingId.substring(idPrefix.length())));
                    } catch (NumberFormatException | IndexOutOfBoundsException e) {
                        log.warning("Ignoring patient ID with an invalid serial: " + existingId);
                    }
                }
            }
        }
        if (maxSerial == Integer.MAX_VALUE) {
            throw new SQLException("Patient ID serial sequence is exhausted for " + idPrefix);
        }
        return maxSerial + 1;
    }

    public static int getNextPatientSerial() throws SQLException {
        return findNextPatientSerial(DatabaseManager.getConnection(), currentPatientIdPrefix());
    }

    private static String currentPatientIdPrefix() {
        LocalDate today = LocalDate.now();
        int year = today.getYear() % 100;
        char monthLetter = (char) ('A' + today.getMonthValue() - 1);
        return String.format("%02d%c%02d-", year, monthLetter, today.getDayOfMonth());
    }

    private static boolean patientIdExists(Connection conn, String patientId) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT 1 FROM patients WHERE id = ?")) {
            stmt.setString(1, patientId);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean isPatientIdConstraintViolation(SQLException exception) {
        String message = exception.getMessage();
        return message != null && (message.contains("UNIQUE constraint failed: patients.id")
                || message.contains("PRIMARY KEY constraint failed: patients.id"));
    }

    private static class PatientSerialException extends SQLException {
        PatientSerialException(String message) {
            super(message);
        }
    }

    private static class PatientIdConflictException extends PatientSerialException {
        PatientIdConflictException(String patientId) {
            super("Patient ID is already in use: " + patientId);
        }
    }

    public static Map<String, String> getPatientById(String id) {
        try {
            Connection conn = DatabaseManager.getConnection();
            PreparedStatement stmt = conn.prepareStatement(
                    "SELECT p.id, p.name, p.age, p.gender, p.contact_phone, p.contact_email, p.address, p.sample, p.referring_doctor_id, p.created_by, p.created_at, p.total_amount, p.amount_paid, p.amount_due, p.payment_remarks, "
                            +
                            "COALESCE(p.referring_doctor_name, rd.full_name, (" +
                            "SELECT rd2.full_name FROM referring_doctors rd2 " +
                            "WHERE CAST(rd2.doctor_id AS TEXT) = CAST(p.referring_doctor_id AS TEXT) LIMIT 1" +
                            ")) AS referring_doctor_name, " +
                            "(SELECT COUNT(*) FROM test_order WHERE patient_id = p.id and status IN ('Ordered', 'Sample Collected', 'In Lab','Pending')) AS active_tests, "
                            +
                            "(SELECT COUNT(*) FROM test_order WHERE patient_id = p.id and status IN ('Ordered','Sample Collected','Pending','InLab')) AS pending_results "
                            +
                            "FROM patients p " +
                            "LEFT JOIN referring_doctors rd ON p.referring_doctor_id = rd.doctor_id " +
                            "WHERE p.id = ?");
            stmt.setString(1, id);
            log.info("Fetching patient details for ID: " + id + " with SQL: " + stmt.toString());
            ResultSet rs = stmt.executeQuery();

            if (rs.next()) {
                Map<String, String> patient = new HashMap<>();
                patient.put("id", String.valueOf(rs.getString("id")));
                patient.put("name", rs.getString("name"));
                patient.put("age", rs.getString("age"));
                patient.put("gender", rs.getString("gender"));
                patient.put("contact_phone", rs.getString("contact_phone"));
                patient.put("contact_email", rs.getString("contact_email"));
                patient.put("address", rs.getString("address"));
                patient.put("sample", rs.getString("sample"));
                patient.put("referring_doctor_id", String.valueOf(rs.getInt("referring_doctor_id")));
                patient.put("created_by", String.valueOf(rs.getInt("created_by")));
                patient.put("created_at", rs.getString("created_at"));
                patient.put("total_amount", String.valueOf(rs.getDouble("total_amount")));
                patient.put("amount_paid", String.valueOf(rs.getDouble("amount_paid")));
                patient.put("amount_due", String.valueOf(rs.getDouble("amount_due")));
                patient.put("payment_remarks", rs.getString("payment_remarks"));
                // Joined field from ReferringDoctors
                String referringDoctorName = rs.getString("referring_doctor_name");
                patient.put("referring_doctor_name", referringDoctorName != null ? referringDoctorName : "-");

                // Aggregated counts from test_order
                patient.put("active_tests", String.valueOf(rs.getInt("active_tests")));
                patient.put("pending_results", String.valueOf(rs.getInt("pending_results")));
                return patient;
            }
        } catch (SQLException e) {
            log.severe("Failed to fetch patient: " + e.getMessage());
            e.printStackTrace();
        }
        return new HashMap<>();
    }

    public static String getDashboardStatsJson() throws SQLException {
        try {
            Connection conn = DatabaseManager.getConnection();
            PreparedStatement stmt = conn.prepareStatement(
                    "SELECT " +
                            "  (SELECT COUNT(*) FROM patients) AS total_patients, " +
                            "  (SELECT COUNT(*) FROM test_order WHERE status IN ('Pending','Ordered','SampleCollected','InLab')) AS active_tests, "
                            +
                            "  (SELECT COUNT(*) FROM test_order WHERE status IN ('Pending','Ordered','SampleCollected')) AS pending_results, "
                            +
                            "  (SELECT COUNT(*) FROM test_order WHERE status IN ('Ready','Delivered')) AS completed_reports");
            ResultSet rs = stmt.executeQuery();

            if (!rs.next()) {
                // Shouldn't happen; return zeros as fallback
                return "{\"totalPatients\":0,\"activeTests\":0,\"pendingResults\":0,\"completedReports\":0}";
            }

            long totalPatients = rs.getLong("total_patients");
            long activeTests = rs.getLong("active_tests");
            long pendingResults = rs.getLong("pending_results");
            long completedReports = rs.getLong("completed_reports");

            // Build JSON (simple, safe for numeric values)
            String json = String.format(
                    "{\"totalPatients\":%d,\"activeTests\":%d,\"pendingResults\":%d,\"completedReports\":%d}",
                    totalPatients, activeTests, pendingResults, completedReports);

            log.info("Dashboard stats: totalPatients=" + totalPatients + ", activeTests=" + activeTests
                    + ", pendingResults=" + pendingResults + ", completedReports=" + completedReports);
            return json;
        } catch (SQLException e) {
            log.severe("Failed to fetch dashboard stats: " + e.getMessage());
        }
        return "{\"totalPatients\":0,\"activeTests\":0,\"pendingResults\":0,\"completedReports\":0}";
    }

    public static String getAllPatientsJson() throws SQLException {
        return getAllPatientsJson(null, null);
    }

    public static String getAllPatientsJson(String dateFrom, String dateTo) throws SQLException {
        return getAllPatientsJson(dateFrom, dateTo, true);
    }

    public static String getAllPatientsJson(String dateFrom, String dateTo, boolean includeCommission) throws SQLException {
        StringBuilder json = new StringBuilder();
        json.append("{\"patients\":[");

        String sql = "SELECT p.id,p.name,p.age,p.gender,p.created_at,p.referring_doctor_id," +
                "COALESCE(p.referring_doctor_name, d.full_name) AS referring_doctor_name,t.id AS order_id, " +
                "t.panel_name,t.status,t.created_at AS order_created_at," +
                "t.commission_percent,t.commission_amount,COALESCE(t.price_override, pnl.price) AS panel_price " +
                "FROM patients p " +
                "LEFT JOIN referring_doctors d " +
                "ON p.referring_doctor_id = d.doctor_id " +
                "LEFT JOIN test_order t " +
                "ON p.id = t.patient_id " +
                "LEFT JOIN panels pnl " +
                "ON t.panel_id = pnl.panel_id ";

        // Add WHERE clause for date range filtering
        if ((dateFrom != null && !dateFrom.isEmpty()) || (dateTo != null && !dateTo.isEmpty())) {
            sql += "WHERE 1=1 ";
            if (dateFrom != null && !dateFrom.isEmpty()) {
                sql += "AND DATE(p.created_at) >= DATE('" + dateFrom + "') ";
            }
            if (dateTo != null && !dateTo.isEmpty()) {
                sql += "AND DATE(p.created_at) <= DATE('" + dateTo + "') ";
            }
        }

        sql += "ORDER BY p.created_at DESC, t.created_at DESC";

        log.info(sql);

        Connection conn = DatabaseManager.getConnection();
        PreparedStatement stmt = null;
        ResultSet rs = null;

        try {
            stmt = conn.prepareStatement(sql);
            rs = stmt.executeQuery();

            boolean first = true;
            while (rs.next()) {
                if (!first) {
                    json.append(",");
                }
                first = false;

                String id = rs.getString("id");
                log.info("Processing patient id: " + id);
                String name = rs.getString("name");
                String age = rs.getString("age");
                String gender = rs.getString("gender");
                String createdAt = rs.getString("created_at");
                int referringDoctorId = rs.getInt("referring_doctor_id");
                String referringDoctorName = rs.getString("referring_doctor_name");
                Double test_price = rs.getDouble("panel_price");
                String commission_percent = rs.getString("commission_percent");
                String commission_amount = rs.getString("commission_amount");
                log.info("referringDoctorName" + referringDoctorName);
                json.append("{")
                        .append("\"id\":\"").append(id).append("\"")
                        .append(",\"name\":\"").append(escapeJson(name)).append("\"")
                        .append(",\"age\":").append(age != null ? ("\"" + escapeJson(age) + "\"") : "null")
                        .append(",\"gender\":").append(gender != null ? ("\"" + escapeJson(gender) + "\"") : "null")
                        .append(",\"created_at\":")
                        .append(createdAt != null ? ("\"" + escapeJson(createdAt) + "\"") : "null")
                        .append(",\"referring_doctor_id\":").append(referringDoctorId)
                        .append(",\"referring_doctor_name\":")
                        .append(referringDoctorName != null ? ("\"" + escapeJson(referringDoctorName) + "\"") : "null")
                        .append(",\"test_price\":").append(test_price != null ? test_price : 0);
                if (includeCommission) {
                    json.append(",\"commission_percent\":")
                            .append(commission_percent != null ? ("\"" + escapeJson(commission_percent) + "\"") : "null")
                            .append(",\"commission_amount\":")
                            .append(commission_amount != null ? ("\"" + escapeJson(commission_amount) + "\"") : "null");
                }
                json.append("}");
            }

            json.append("]}");
            return json.toString();
        } catch (SQLException e) {
            log.severe("Failed to fetch all patients: " + e.getMessage());
            return "{\"patients\":[]}";
        } finally {
            // Properly close resources
            if (rs != null) {
                try {
                    rs.close();
                } catch (SQLException e) {
                    log.severe("Error closing ResultSet: " + e.getMessage());
                }
            }
            if (stmt != null) {
                try {
                    stmt.close();
                } catch (SQLException e) {
                    log.severe("Error closing PreparedStatement: " + e.getMessage());
                }
            }
        }
    }

    public static String getRecentPatientsJson() throws SQLException {
        return getRecentPatientsJson(5, "created_at", "DESC");
    }

    public static String getRecentPatientsJson(int limit, String sort, String order) throws SQLException {
        StringBuilder json = new StringBuilder();
        json.append("{\"patients\":[");

        String safeSort = validateSortColumn(sort);
        String safeOrder = validateOrder(order);

        String sql = "SELECT id, name, age, gender, created_at FROM patients " +
                "ORDER BY " + safeSort + " " + safeOrder + " LIMIT ?";

        try {
            Connection conn = DatabaseManager.getConnection();
            PreparedStatement stmt = conn.prepareStatement(sql);
            stmt.setInt(1, limit);
            ResultSet rs = stmt.executeQuery();

            boolean first = true;
            while (rs.next()) {
                if (!first) {
                    json.append(",");
                }
                first = false;

                String id = rs.getString("id");
                String name = rs.getString("name");
                String age = rs.getString("age");
                String gender = rs.getString("gender");
                String createdAt = rs.getString("created_at");

                json.append("{")
                        .append("\"id\":\"").append(id).append("\"")
                        .append(",\"name\":\"").append(escapeJson(name)).append("\"")
                        .append(",\"age\":").append(age != null ? ("\"" + escapeJson(age) + "\"") : "null")
                        .append(",\"gender\":").append(gender != null ? ("\"" + escapeJson(gender) + "\"") : "null")
                        .append(",\"created_at\":")
                        .append(createdAt != null ? ("\"" + escapeJson(createdAt) + "\"") : "null")
                        .append("}");
            }

            json.append("]}");
            return json.toString();
        } catch (SQLException e) {
            log.severe("Failed to fetch recent patients: " + e.getMessage());
            return "{\"patients\":[]}";
        }
    }

    public static String searchPatientsJson(String search, String gender, String createdFrom, String createdTo) throws SQLException {
        StringBuilder json = new StringBuilder();
        json.append("{\"patients\":[");

        StringBuilder sql = new StringBuilder("SELECT id, name, age, gender, created_at FROM patients");
        java.util.List<String> filters = new java.util.ArrayList<>();
        log.info("Received search parameters: search='" + search);
        if (search != null && !search.isEmpty()) {
            String phoneDigits = search.replaceAll("\\D", "");
            String normalizedPhone = "replace(replace(replace(replace(replace(replace(contact_phone, '+', ''), ' ', ''), '-', ''), '(', ''), ')', ''), '.', '')";
            filters.add("(id = ? OR LOWER(name) LIKE ? OR contact_phone LIKE ?"
                    + (phoneDigits.isEmpty() ? "" : " OR " + normalizedPhone + " LIKE ?") + ")");
        }
        if (gender != null && !gender.isEmpty()) {
            filters.add("gender = ?");
        }
        // Use date() on created_at to support ISO timestamps with T/Z and make comparisons by date
        if (createdFrom != null && !createdFrom.isEmpty() && createdTo != null && !createdTo.isEmpty()) {
            filters.add("(date(created_at) >= ? AND date(created_at) <= ?)");
        } else if (createdFrom != null && !createdFrom.isEmpty()) {
            filters.add("date(created_at) >= ?");
        } else if (createdTo != null && !createdTo.isEmpty()) {
            filters.add("date(created_at) <= ?");
        }

        if (!filters.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", filters));
        }

        sql.append(" ORDER BY created_at DESC");

        log.info("Executing patient search with SQL: " + sql.toString());

        try {
            Connection conn = DatabaseManager.getConnection();
            PreparedStatement stmt = conn.prepareStatement(sql.toString());

            int index = 1;
            if (search != null && !search.isEmpty()) {
                stmt.setString(index++, search);
                stmt.setString(index++, "%" + search.toLowerCase(Locale.ROOT) + "%");
                stmt.setString(index++, "%" + search + "%");
                String phoneDigits = search.replaceAll("\\D", "");
                if (!phoneDigits.isEmpty()) {
                    stmt.setString(index++, "%" + phoneDigits + "%");
                }
            }
            if (gender != null && !gender.isEmpty()) {
                stmt.setString(index++, gender);
            }

            if (createdFrom != null && !createdFrom.isEmpty() && createdTo != null && !createdTo.isEmpty()) {
                // Bind date strings (YYYY-MM-DD) — date(created_at) will be compared against these
                stmt.setString(index++, createdFrom);
                stmt.setString(index++, createdTo);
            } else if (createdFrom != null && !createdFrom.isEmpty()) {
                stmt.setString(index++, createdFrom);
            } else if (createdTo != null && !createdTo.isEmpty()) {
                stmt.setString(index++, createdTo);
            }
            log.info("Prepared statement parameters set. Executing query...");
            ResultSet rs = stmt.executeQuery();

            boolean first = true;
            while (rs.next()) {
                log.info("Found patient match: id=" + rs.getString("id") + ", name=" + rs.getString("name"));
                if (!first) {
                    json.append(",");
                }
                first = false;

                String id = rs.getString("id");
                String name = rs.getString("name");
                String age = rs.getString("age");
                String genderValue = rs.getString("gender");
                String createdAtValue = rs.getString("created_at");
                log.info("Patient data: id=" + id + ", name=" + name + ", age=" + age + ", gender=" + genderValue
                        + ", created_at=" + createdAtValue);

                json.append("{")
                        .append("\"id\":\"").append(id).append("\"")
                        .append(",\"name\":\"").append(escapeJson(name)).append("\"")
                        .append(",\"age\":").append(age != null ? ("\"" + escapeJson(age) + "\"") : "null")
                        .append(",\"gender\":")
                        .append(genderValue != null ? ("\"" + escapeJson(genderValue) + "\"") : "null")
                        .append(",\"created_at\":")
                        .append(createdAtValue != null ? ("\"" + escapeJson(createdAtValue) + "\"") : "null")
                        .append("}");
            }

            json.append("]}");
            return json.toString();
        } catch (SQLException e) {
            log.severe("Failed to search patients: " + e.getMessage());
            return "{\"patients\":[]}";
        }
    }

    public static void deletePatient(String patientId) throws SQLException {
        Connection conn = DatabaseManager.getConnection();
        log.info("Starting delete for patient id=" + patientId);
        try {
            conn.setAutoCommit(false);

            // Delete components for all test orders of this patient
            String deleteComponentsSql = "DELETE FROM test_order_component WHERE test_order_id IN (SELECT id FROM test_order WHERE patient_id = ?)";
            try (PreparedStatement delCompStmt = conn.prepareStatement(deleteComponentsSql)) {
                delCompStmt.setString(1, patientId);
                int compRows = delCompStmt.executeUpdate();
                log.info("Deleted test_order_component rows for patient id=" + patientId + ", rows affected: "
                        + compRows);
            }

            // Delete test orders for this patient
            String deleteOrdersSql = "DELETE FROM test_order WHERE patient_id = ?";
            try (PreparedStatement delOrderStmt = conn.prepareStatement(deleteOrdersSql)) {
                delOrderStmt.setString(1, patientId);
                int orderRows = delOrderStmt.executeUpdate();
                log.info("Deleted test_order rows for patient id=" + patientId + ", rows affected: " + orderRows);
            }

            // Finally delete the patient record
            String deletePatientSql = "DELETE FROM patients WHERE id = ?";
            try (PreparedStatement delPatientStmt = conn.prepareStatement(deletePatientSql)) {
                delPatientStmt.setString(1, patientId);
                int patientRows = delPatientStmt.executeUpdate();
                log.info("Deleted patient id=" + patientId + ", rows affected: " + patientRows);
            }

            conn.commit();
            log.info("Completed delete transaction for patient id=" + patientId);
        } catch (SQLException e) {
            log.severe("Error deleting patient id=" + patientId + ": " + e.getMessage());
            try {
                conn.rollback();
                log.info("Rollback completed for patient delete: id=" + patientId);
            } catch (SQLException rbEx) {
                log.severe("Rollback failed: " + rbEx.getMessage());
            }
            throw e;
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException ex) {
                log.warning("Failed to restore autocommit after delete: " + ex.getMessage());
            }
        }
    }

    private static String validateSortColumn(String sort) {
        if (sort == null) {
            return "created_at";
        }
        switch (sort) {
            case "id":
            case "name":
            case "age":
            case "gender":
            case "created_at":
                return sort;
            default:
                return "created_at";
        }
    }

    public static String getPatientTestOrdersJson(String patientId) throws SQLException {
        log.info("Fetching test orders for patient ID: " + patientId);
        StringBuilder json = new StringBuilder();
        json.append("{\"testOrders\":[");

        String sql = "SELECT t.id as order_id, t.panel_id, COALESCE(NULLIF(t.panel_name, ''), p.panel_name) AS panel_name, p.description AS panel_description, t.sample_collected_at, t.notes, t.status, t.created_at, "
                +
                "t.commission_percent, t.discount_applied, " +
                "COALESCE(NULLIF(cat.category_name, ''), NULLIF(p.category_name, ''), 'Uncategorized') AS category_name, " +
                "cat.description AS category_description, COALESCE(cat.rank, 1000) AS category_rank, " +
                "COALESCE(t.price_override, p.price) AS panel_price, " +
                "c.id as component_row_id, c.component_id, " +
                "COALESCE(NULLIF(c.component_name, ''), mc.component_name) AS component_name, c.result_value, " +
                "COALESCE(NULLIF(c.unit, ''), mc.unit) AS unit, " +
                "COALESCE(NULLIF(c.reference_range, ''), mc.normal_range) AS reference_range, c.flag, " +
                "mc.remarks AS custom_text "
                +
                "FROM test_order t " +
                "LEFT JOIN panels p ON t.panel_id = p.panel_id " +
                "LEFT JOIN categories cat ON cat.category_id = p.category_id " +
                "LEFT JOIN test_order_component c ON t.id = c.test_order_id " +
                "LEFT JOIN components mc ON mc.component_id = c.component_id " +
                " OR (COALESCE(c.component_id, 0) = 0 AND mc.component_name = c.component_name) " +
                "WHERE t.patient_id = ? " +
                "ORDER BY COALESCE(cat.rank, 1000), " +
                "COALESCE(NULLIF(cat.category_name, ''), NULLIF(p.category_name, ''), 'Uncategorized') COLLATE NOCASE, " +
                "t.id, c.id";

        log.info("Executing SQL to fetch test orders and components: " + sql);

        Map<Integer, Map<String, Object>> orders = new java.util.LinkedHashMap<>();

        try {
            Connection conn = DatabaseManager.getConnection();
            PreparedStatement stmt = conn.prepareStatement(sql);
            stmt.setString(1, patientId.trim());
            ResultSet rs = stmt.executeQuery();

            while (rs.next()) {
                int orderId = rs.getInt("order_id");
                Map<String, Object> order = orders.get(orderId);
                if (order == null) {
                    order = new HashMap<>();
                    order.put("id", orderId);
                    order.put("panelId", rs.getInt("panel_id"));
                    order.put("panelName", rs.getString("panel_name"));
                    order.put("panelDescription", rs.getString("panel_description"));
                    order.put("status", rs.getString("status"));
                    order.put("created_at", rs.getString("created_at"));
                    order.put("sampleCollectedAt", rs.getString("sample_collected_at"));
                    order.put("notes", rs.getString("notes"));
                    String categoryName = rs.getString("category_name");
                    order.put("categoryName", categoryName != null ? categoryName : "Uncategorized");
                    order.put("categoryDescription", rs.getString("category_description"));
                    order.put("categoryRank", rs.getDouble("category_rank"));
                    order.put("commissionPercent", rs.getDouble("commission_percent"));
                    order.put("discountApplied", rs.getDouble("discount_applied"));
                    order.put("panelPrice", rs.getDouble("panel_price"));
                    order.put("components", new java.util.ArrayList<Map<String, String>>());
                    orders.put(orderId, order);
                }

                String componentName = rs.getString("component_name");
                if (componentName != null) {
                    Map<String, String> component = new HashMap<>();
                    component.put("component_row_id", rs.getString("component_row_id"));
                    component.put("component_id", String.valueOf(rs.getInt("component_id")));
                    component.put("component_name", componentName);
                    component.put("unit", rs.getString("unit"));
                    component.put("reference_range", rs.getString("reference_range"));
                    component.put("custom_text", rs.getString("custom_text"));
                    component.put("result_value", rs.getString("result_value"));
                    component.put("flag", rs.getString("flag"));
                    @SuppressWarnings("unchecked")
                    java.util.List<Map<String, String>> components = (java.util.List<Map<String, String>>) order
                            .get("components");
                    components.add(component);
                }
            }
            log.info("Fetched test orders for patient ID: " + patientId);

            log.info(orders.values().size() + " orders found. Building JSON response...");

            boolean firstOrder = true;
            for (Map<String, Object> order : orders.values()) {
                log.info("Processing order ID: " + order.get("id") + ", panelName: " + order.get("panelName"));
                if (!firstOrder) {
                    json.append(",");
                }
                firstOrder = false;

                json.append("{");
                json.append("\"id\":").append(order.get("id"));
                json.append(",\"panelId\":").append(order.get("panelId"));
                json.append(",\"panelName\":\"").append(escapeJson(String.valueOf(order.get("panelName"))))
                        .append("\"");
                json.append(",\"panelDescription\":\"")
                        .append(escapeJson((String) order.get("panelDescription"))).append("\"");
                json.append(",\"status\":\"").append(escapeJson(String.valueOf(order.get("status")))).append("\"");
                json.append(",\"created_at\":")
                        .append(order.get("created_at") != null
                                ? ("\"" + escapeJson(String.valueOf(order.get("created_at"))) + "\"")
                                : "null");
                json.append(",\"sampleCollectedAt\":")
                        .append(order.get("sampleCollectedAt") != null
                                ? ("\"" + escapeJson(String.valueOf(order.get("sampleCollectedAt"))) + "\"")
                                : "null");
                json.append(",\"notes\":\"").append(escapeJson((String) order.get("notes"))).append("\"");
                json.append(",\"categoryName\":\"").append(escapeJson(String.valueOf(order.get("categoryName"))))
                        .append("\"");
                json.append(",\"categoryDescription\":\"")
                        .append(escapeJson((String) order.get("categoryDescription"))).append("\"");
                json.append(",\"categoryRank\":").append(order.get("categoryRank"));
                json.append(",\"commissionPercent\":")
                        .append(order.get("commissionPercent") != null ? order.get("commissionPercent") : "0");
                json.append(",\"discountApplied\":")
                        .append(order.get("discountApplied") != null ? order.get("discountApplied") : "0");
                json.append(",\"panelPrice\":").append(order.get("panelPrice") != null ? order.get("panelPrice") : "0");

                json.append(",\"components\":[");

                log.info("JSON String " + json.toString());
                @SuppressWarnings("unchecked")
                java.util.List<Map<String, String>> components = (java.util.List<Map<String, String>>) order
                        .get("components");
                log.info("Processing " + components.size() + " components for order ID: " + components);
                boolean firstComponent = true;
                for (Map<String, String> component : components) {
                    if (!firstComponent) {
                        json.append(",");
                    }
                    firstComponent = false;
                    json.append("{");
                    json.append("\"component_row_id\":").append(component.get("component_row_id"));
                    json.append(",\"component_id\":")
                            .append(component.get("component_id") != null ? component.get("component_id") : "0");
                    json.append(",\"component_name\":\"").append(escapeJson(component.get("component_name")))
                            .append("\"");
                    json.append(",\"unit\":\"").append(escapeJson(component.get("unit"))).append("\"");
                    json.append(",\"reference_range\":\"").append(escapeJson(component.get("reference_range")))
                            .append("\"");
                    json.append(",\"custom_text\":\"").append(escapeJson(component.get("custom_text"))).append("\"");
                    json.append(",\"result_value\":\"").append(escapeJson(component.get("result_value"))).append("\"");
                    json.append(",\"flag\":\"").append(escapeJson(component.get("flag"))).append("\"");
                    json.append("}");
                }
                json.append("]}");
            }
            json.append("]}");
            return json.toString();
        } catch (SQLException e) {
            log.severe("Failed to fetch test orders: " + e.getMessage());
            return "{\"testOrders\":[]}";
        }
    }

    /**
     * Update test_order record with sample collection date, status, notes.
     */
    public static void updateTestOrder(int testOrderId, String sampleCollectedAt, String status, String notes)
            throws SQLException {
        Connection conn = DatabaseManager.getConnection();
        String utcNow = ZonedDateTime.now(ZoneOffset.UTC).format(UTC_FORMATTER);

        String sql = "UPDATE test_order SET sample_collected_at = ?, status = ?, notes = ?, updated_at = ? WHERE id = ?";
        log.info("Updating test_order id=" + testOrderId + " sampleCollectedAt=" + sampleCollectedAt + " status="
                + status);
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, sampleCollectedAt);
            stmt.setString(2, status);
            stmt.setString(3, notes);
            stmt.setString(4, utcNow);
            stmt.setInt(5, testOrderId);
            int rows = stmt.executeUpdate();
            log.info("test_order updated, rows affected: " + rows);
        }
    }

    private static String validateOrder(String order) {
        if (order == null) {
            return "DESC";
        }
        String normalized = order.trim().toUpperCase();
        if ("ASC".equals(normalized) || "DESC".equals(normalized)) {
            return normalized;
        }
        return "DESC";
    }

    public static void recalculatePatientBilling(Connection conn, String patientId, double amountPaid)
            throws SQLException {
        BigDecimal panelTotal = BigDecimal.ZERO;
        String calculateSql = "SELECT COALESCE(t.price_override, p.price) AS price, "
                + "COALESCE(t.discount_applied, 0) AS discount " +
                "FROM test_order t " +
                "JOIN panels p ON t.panel_id = p.panel_id " +
                "WHERE t.patient_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(calculateSql)) {
            stmt.setString(1, patientId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    double price = rs.getDouble("price");
                    if (!rs.wasNull()) {
                        panelTotal = panelTotal.add(
                                calculateDiscountedPrice(price, rs.getDouble("discount")));
                    }
                }
            }
        }

        double totalAmount = panelTotal.doubleValue();
        double amountDue = totalAmount - amountPaid;

        String updateSql = "UPDATE patients SET total_amount = ?, amount_paid = ?, amount_due = ? WHERE id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
            stmt.setDouble(1, totalAmount);
            stmt.setDouble(2, amountPaid);
            stmt.setDouble(3, amountDue);
            stmt.setString(4, patientId);
            stmt.executeUpdate();
            log.info("Recalculated billing for patient " + patientId + ": total_amount=" + totalAmount
                    + ", amount_paid=" + amountPaid + ", amount_due=" + amountDue);
        }
    }

    public static void updatePatientPayment(String patientId, double amountPaid) throws SQLException {
        updatePatientPayment(patientId, amountPaid, null);
    }

    public static void updatePatientPayment(String patientId, double amountPaid, String paymentRemarks)
            throws SQLException {
        if (Double.isNaN(amountPaid) || Double.isInfinite(amountPaid) || amountPaid < 0) {
            throw new IllegalArgumentException("Paid amount must be a non-negative number");
        }

        Connection conn = DatabaseManager.getConnection();
        try (PreparedStatement stmt = conn.prepareStatement(
                "UPDATE patients SET amount_paid = ?, amount_due = total_amount - ?, "
                        + "payment_remarks = COALESCE(?, payment_remarks) WHERE id = ?")) {
            stmt.setDouble(1, amountPaid);
            stmt.setDouble(2, amountPaid);
            stmt.setString(3, paymentRemarks);
            stmt.setString(4, patientId);
            if (stmt.executeUpdate() == 0) {
                throw new IllegalArgumentException("Patient not found: " + patientId);
            }
        }
    }

    public static byte[] generateInvoicePdf(String patientId) throws SQLException, IOException {
        Map<String, String> patient = getPatientById(patientId);
        if (patient.isEmpty()) {
            throw new IllegalArgumentException("Patient not found");
        }

        List<Map<String, String>> items = new ArrayList<>();
        String sql = "SELECT t.panel_name, COALESCE(t.price_override, p.price) AS price, "
                + "COALESCE(t.discount_applied, 0) AS discount "
                + "FROM test_order t LEFT JOIN panels p ON t.panel_id = p.panel_id "
                + "WHERE t.patient_id = ? ORDER BY t.id";
        Connection conn = DatabaseManager.getConnection();
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, patientId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    double price = rs.getDouble("price");
                    double discount = rs.getDouble("discount");
                    BigDecimal amount = calculateDiscountedPrice(price, discount);
                    Map<String, String> item = new HashMap<>();
                    item.put("name", rs.getString("panel_name"));
                    item.put("amount", formatAmount(amount.doubleValue()));
                    items.add(item);
                }
            }
        }

        double paid = parseAmount(patient.get("amount_paid"));
        double due = parseAmount(patient.get("amount_due"));
        double total = parseAmount(patient.get("total_amount"));
        String receiptDate = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yy"));
        Map<String, String> labProfile = LabProfileService.getLabProfile(1);
        String labName = labProfile.get("lab_name") == null || labProfile.get("lab_name").trim().isEmpty()
                ? "BHARAT PATHOLOGY" : labProfile.get("lab_name");
        String labAddress = labProfile.get("address") == null || labProfile.get("address").trim().isEmpty()
                ? "RAGHAVNAGAR DEORIA" : labProfile.get("address");
        String labPhone = labProfile.get("contact_number") == null || labProfile.get("contact_number").trim().isEmpty()
                ? "9839715692" : labProfile.get("contact_number");
        byte[] logoBytes = labProfile.get("logo_image") == null
                ? null : Base64.getDecoder().decode(labProfile.get("logo_image"));

        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(360, 540));
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                float left = 28;
                float right = 332;
                float y = 510;

                float headerTextX = 125;
                if (logoBytes != null) {
                    PDImageXObject logo = PDImageXObject.createFromByteArray(document, logoBytes, "lab-logo");
                    float logoScale = Math.min(42f / logo.getWidth(), 42f / logo.getHeight());
                    stream.drawImage(logo, left, 480, logo.getWidth() * logoScale, logo.getHeight() * logoScale);
                    headerTextX = 82;
                }
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 14, headerTextX, y,
                        truncatePdfText(labName, 25));
                y -= 16;
                writePdfText(stream, PDType1Font.HELVETICA, 9, headerTextX + 12, y,
                        truncatePdfText(labAddress, 36));
                y -= 12;
                writePdfText(stream, PDType1Font.HELVETICA, 8, headerTextX + 12, y,
                        "PHONE: " + truncatePdfText(labPhone, 15));
                if (labProfile.get("registration_number") != null
                        && !labProfile.get("registration_number").trim().isEmpty()) {
                    writePdfText(stream, PDType1Font.HELVETICA_BOLD, 8, 205, y,
                            "REG. NO: " + truncatePdfText(labProfile.get("registration_number"), 18));
                }
                y -= 18;
                stream.moveTo(left, y);
                stream.lineTo(right, y);
                stream.stroke();
                y -= 15;
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 9, left + 4, y, "NO: " + patientId);
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 9, 235, y, "DATE: " + receiptDate);
                y -= 15;
                writePdfText(stream, PDType1Font.HELVETICA, 9, left + 4, y, "TO: " + safePdfText(patient.get("name")));
                y -= 14;
                writePdfText(stream, PDType1Font.HELVETICA, 9, left + 4, y,
                        "REF BY: " + safePdfText(patient.get("referring_doctor_name")));
                y -= 16;
                stream.moveTo(left, y);
                stream.lineTo(right, y);
                stream.stroke();
                y -= 15;
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 8, left + 5, y, "Sr. No.");
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 8, left + 45, y, "DESCRIPTION");
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 8, 278, y, "AMOUNT");
                y -= 12;

                int itemNumber = 1;
                for (Map<String, String> item : items) {
                    writePdfText(stream, PDType1Font.HELVETICA, 8, left + 8, y, String.valueOf(itemNumber++));
                    writePdfText(stream, PDType1Font.HELVETICA, 8, left + 45, y,
                            truncatePdfText(item.get("name"), 31));
                    writePdfText(stream, PDType1Font.HELVETICA, 8, 278, y, item.get("amount"));
                    y -= 13;
                }

                stream.moveTo(left, y + 5);
                stream.lineTo(right, y + 5);
                stream.stroke();
                y -= 10;
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 9, 206, y, "TOTAL");
                writePdfText(stream, PDType1Font.HELVETICA, 9, 278, y, formatAmount(total));
                y -= 15;
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 9, 206, y, "PAID");
                writePdfText(stream, PDType1Font.HELVETICA, 9, 278, y, formatAmount(paid));
                y -= 15;
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 9, 206, y, "DUE");
                writePdfText(stream, PDType1Font.HELVETICA, 9, 278, y, formatAmount(due));
                y -= 20;
                stream.moveTo(left, y);
                stream.lineTo(right, y);
                stream.stroke();
                y -= 22;
                writePdfText(stream, PDType1Font.HELVETICA, 8, 46, y, "(E & O.E)");
                writePdfText(stream, PDType1Font.HELVETICA_BOLD, 9, 178, y,
                        "For - " + truncatePdfText(labName, 20));
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    private static double parseAmount(String value) {
        try {
            return value == null ? 0.0 : Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private static BigDecimal calculateDiscountedPrice(double price, double discount) {
        BigDecimal discountedPercent = BigDecimal.valueOf(100).subtract(BigDecimal.valueOf(discount));
        return BigDecimal.valueOf(price)
                .multiply(discountedPercent)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    private static String formatAmount(double amount) {
        return String.format(Locale.US, "%.2f", amount);
    }

    private static String safePdfText(String value) {
        return value == null || value.trim().isEmpty() ? "-" : value.replaceAll("[^\\x20-\\x7E]", "?");
    }

    private static String truncatePdfText(String value, int maxLength) {
        String text = safePdfText(value);
        return text.length() <= maxLength ? text : text.substring(0, maxLength - 3) + "...";
    }

    private static void writePdfText(PDPageContentStream stream, PDType1Font font, int size, float x, float y,
            String text) throws IOException {
        stream.beginText();
        stream.setFont(font, size);
        stream.newLineAtOffset(x, y);
        stream.showText(safePdfText(text));
        stream.endText();
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

}
