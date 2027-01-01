package labreport.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import labreport.db.DatabaseManager;
import labreport.server.PatientHandler;

public class PatientServicePatientSerialTest {
    private Field connectionField;
    private Connection previousConnection;
    private Connection testConnection;

    @Before
    public void setUp() throws Exception {
        connectionField = DatabaseManager.class.getDeclaredField("connection");
        connectionField.setAccessible(true);
        previousConnection = (Connection) connectionField.get(null);
        testConnection = DriverManager.getConnection("jdbc:sqlite::memory:");
        connectionField.set(null, testConnection);

        try (Statement statement = testConnection.createStatement()) {
            statement.execute("CREATE TABLE patients (" +
                    "id TEXT PRIMARY KEY, name TEXT NOT NULL, age INTEGER, gender TEXT, contact_phone TEXT, " +
                    "contact_email TEXT, address TEXT, referring_doctor_id INTEGER, referring_doctor_name TEXT, " +
                    "created_by INTEGER NOT NULL, created_at TEXT, sample TEXT NOT NULL DEFAULT 'IN LAB', total_amount NUMERIC DEFAULT 0, " +
                    "amount_paid NUMERIC DEFAULT 0, amount_due NUMERIC DEFAULT 0, payment_remarks TEXT)");
            statement.execute("CREATE TABLE referring_doctors (doctor_id INTEGER PRIMARY KEY, full_name TEXT)");
            statement.execute("CREATE TABLE test_order (id INTEGER, patient_id TEXT, status TEXT, panel_id INTEGER, discount_applied NUMERIC, price_override NUMERIC)");
            statement.execute("CREATE TABLE panels (panel_id INTEGER, price NUMERIC)");
        }
    }

    @After
    public void tearDown() throws Exception {
        if (testConnection != null) {
            testConnection.close();
        }
        connectionField.set(null, previousConnection);
    }

    @Test
    public void blankSerialUsesNextAvailableNumber() throws Exception {
        String firstPatientId = createPatient(null);
        assertEquals(patientIdPrefix() + "1", firstPatientId);
        assertEquals("IN LAB", PatientService.getPatientById(firstPatientId).get("sample"));
        assertEquals(patientIdPrefix() + "2", createPatient(""));
    }

    @Test
    public void patientNameIsStoredInUppercaseOnCreate() throws Exception {
        PatientService.CreatePatientRequest request = new PatientService.CreatePatientRequest();
        request.name = "mIxEd Case Patient";
        request.created_by = 1;
        PatientService.CreatePatientResponse response = PatientService.createPatient(request);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);

        @SuppressWarnings("unchecked")
        Map<String, Object> patient = (Map<String, Object>) response.createdObjects.get("patient");
        assertEquals("MIXED CASE PATIENT", patient.get("name"));
        try (Statement statement = testConnection.createStatement();
                java.sql.ResultSet result = statement.executeQuery("SELECT name FROM patients")) {
            assertTrue(result.next());
            assertEquals("MIXED CASE PATIENT", result.getString("name"));
        }
    }

    @Test
    public void manualSerialCanBeHigherOrLowerThanNextAndAutomaticSequenceFollowsMaximum() throws Exception {
        assertEquals(patientIdPrefix() + "1", createPatient(null));
        assertEquals(patientIdPrefix() + "9", createPatient("9"));
        assertEquals(patientIdPrefix() + "4", createPatient("4"));
        assertEquals(10, PatientService.getNextPatientSerial());
        assertEquals(patientIdPrefix() + "10", createPatient(null));
    }

    @Test
    public void duplicateManualSerialIsRejected() throws Exception {
        assertEquals(patientIdPrefix() + "9", createPatient("9"));
        PatientService.CreatePatientResponse duplicateResponse = savePatient("9");

        assertFalse(duplicateResponse.validationResult.valid);
        assertTrue(duplicateResponse.validationResult.errors.toString()
                .contains("Patient ID is already in use: " + patientIdPrefix() + "9"));
        try (Statement statement = testConnection.createStatement();
                java.sql.ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM patients")) {
            assertTrue(result.next());
            assertEquals(1, result.getInt(1));
        }
    }

    @Test
    public void createRequestParserPassesManualSerialToPatientCreation() throws Exception {
        assertEquals(patientIdPrefix() + "1", createPatient(null));
        assertEquals(patientIdPrefix() + "2", createPatient(null));
        assertEquals(patientIdPrefix() + "3", createPatient(null));

        java.lang.reflect.Method parseRequest = PatientHandler.class.getDeclaredMethod("parseRequest", String.class);
        parseRequest.setAccessible(true);
        PatientService.CreatePatientRequest request = (PatientService.CreatePatientRequest) parseRequest.invoke(
                new PatientHandler(),
                "{\"name\":\"Parser Test\",\"created_by\":1,\"patient_serial\":4}");
        assertEquals("4", request.patient_serial);

        PatientService.CreatePatientResponse response = PatientService.createPatient(request);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);
        @SuppressWarnings("unchecked")
        Map<String, Object> patient = (Map<String, Object>) response.createdObjects.get("patient");
        assertEquals(patientIdPrefix() + "4", patient.get("id"));
    }

    @Test
    public void freeTextReferralIsStoredOnPatientWithoutCreatingDoctorMasterEntry() throws Exception {
        java.lang.reflect.Method parseRequest = PatientHandler.class.getDeclaredMethod("parseRequest", String.class);
        parseRequest.setAccessible(true);
        PatientService.CreatePatientRequest request = (PatientService.CreatePatientRequest) parseRequest.invoke(
                new PatientHandler(),
                "{\"name\":\"Referral Test\",\"created_by\":1,\"referring_doctor_name\":\"  Dr. Example  \"}");

        PatientService.CreatePatientResponse response = PatientService.createPatient(request);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);
        @SuppressWarnings("unchecked")
        Map<String, Object> createdPatient = (Map<String, Object>) response.createdObjects.get("patient");
        String patientId = (String) createdPatient.get("id");
        assertEquals("Dr. Example", createdPatient.get("referring_doctor_name"));
        assertEquals("Dr. Example", PatientService.getPatientById(patientId).get("referring_doctor_name"));

        try (Statement statement = testConnection.createStatement();
                java.sql.ResultSet result = statement.executeQuery(
                        "SELECT COUNT(*) FROM referring_doctors")) {
            assertTrue(result.next());
            assertEquals(0, result.getInt(1));
        }
    }

    @Test
    public void sampleSelectionIsStoredAndReturnedForReports() throws Exception {
        java.lang.reflect.Method parseRequest = PatientHandler.class.getDeclaredMethod("parseRequest", String.class);
        parseRequest.setAccessible(true);
        PatientService.CreatePatientRequest request = (PatientService.CreatePatientRequest) parseRequest.invoke(
                new PatientHandler(),
                "{\"name\":\"Sample Test Patient\",\"created_by\":1,\"sample\":\"OUT LAB\"}");

        PatientService.CreatePatientResponse response = PatientService.createPatient(request);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);
        @SuppressWarnings("unchecked")
        Map<String, Object> createdPatient = (Map<String, Object>) response.createdObjects.get("patient");
        String patientId = (String) createdPatient.get("id");

        assertEquals("OUT LAB", createdPatient.get("sample"));
        assertEquals("OUT LAB", PatientService.getPatientById(patientId).get("sample"));
    }

    private String createPatient(String serial) {
        PatientService.CreatePatientResponse response = savePatient(serial);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);
        @SuppressWarnings("unchecked")
        Map<String, Object> patient = (Map<String, Object>) response.createdObjects.get("patient");
        return (String) patient.get("id");
    }

    private PatientService.CreatePatientResponse savePatient(String serial) {
        PatientService.CreatePatientRequest request = new PatientService.CreatePatientRequest();
        request.name = "Serial Test Patient";
        request.created_by = 1;
        request.patient_serial = serial;
        return PatientService.createPatient(request);
    }

    private String patientIdPrefix() {
        LocalDate today = LocalDate.now();
        return String.format("%02d%c%02d-", today.getYear() % 100,
                (char) ('A' + today.getMonthValue() - 1), today.getDayOfMonth());
    }
}
