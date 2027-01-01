package labreport.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import labreport.db.DatabaseManager;
import labreport.server.PatientHandler;

public class PatientBillingSummaryTest {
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
                    "id TEXT PRIMARY KEY, name TEXT, age INTEGER, gender TEXT, contact_phone TEXT, " +
                    "contact_email TEXT, address TEXT, referring_doctor_id INTEGER, referring_doctor_name TEXT, " +
                    "created_by INTEGER, created_at TEXT, updated_at TEXT, sample TEXT NOT NULL DEFAULT 'IN LAB', total_amount NUMERIC DEFAULT 0, " +
                    "amount_paid NUMERIC DEFAULT 0, amount_due NUMERIC DEFAULT 0, payment_remarks TEXT)");
            statement.execute("CREATE TABLE referring_doctors (doctor_id INTEGER PRIMARY KEY, full_name TEXT)");
            statement.execute("CREATE TABLE panels (panel_id INTEGER PRIMARY KEY, panel_name TEXT, price NUMERIC)");
            statement.execute("CREATE TABLE test_order (" +
                    "id INTEGER PRIMARY KEY, patient_id TEXT, panel_id INTEGER, panel_name TEXT, priority TEXT, " +
                    "notes TEXT, status TEXT, created_by INTEGER, created_at TEXT, commission_percent NUMERIC, " +
                    "commission_amount NUMERIC, discount_applied NUMERIC, price_override NUMERIC, updated_at TEXT)");
            statement.execute("CREATE TABLE test_order_component (" +
                    "id INTEGER PRIMARY KEY, test_order_id INTEGER, component_id INTEGER, component_name TEXT, " +
                    "unit TEXT, reference_range TEXT, result_value TEXT, flag TEXT, updated_at TEXT)");
            statement.execute("CREATE TABLE components (" +
                    "component_id INTEGER PRIMARY KEY, component_name TEXT, unit TEXT, normal_range TEXT, " +
                    "remarks TEXT, ageRange TEXT, gender TEXT, status TEXT, panel_id INTEGER)");
            statement.execute("CREATE TABLE lab_profile (" +
                    "lab_id INTEGER PRIMARY KEY, lab_name TEXT, registration_number TEXT, address TEXT, " +
                    "contact_number TEXT, email TEXT, website TEXT, director_name TEXT, license_number TEXT, " +
                    "accreditation TEXT, status TEXT, signature_image BLOB, signature_mime_type TEXT, " +
                    "logo_image BLOB, logo_mime_type TEXT, updated_at TEXT)");
            statement.execute("INSERT INTO patients (id, name, created_by) VALUES ('P-1', 'Billing Test', 1)");
            statement.execute("INSERT INTO lab_profile (lab_id, lab_name, registration_number, address, contact_number) " +
                    "VALUES (1, 'Billing Lab', 'REG-12345', 'Test Address', '1234567890')");
            statement.execute("INSERT INTO panels VALUES (1, 'Panel A', 100)");
            statement.execute("INSERT INTO panels VALUES (2, 'Panel B', 1)");
            statement.execute("INSERT INTO test_order " +
                    "(id, patient_id, panel_id, panel_name, status, discount_applied) " +
                    "VALUES (1, 'P-1', 1, 'Panel A', 'Pending', 0)");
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
    public void normalBillingRecalculationUsesPanelSubtotal() throws Exception {
        PatientService.recalculatePatientBilling(testConnection, "P-1", 0);

        Map<String, String> patient = PatientService.getPatientById("P-1");
        assertEquals(100.0, Double.parseDouble(patient.get("total_amount")), 0.001);
        assertEquals(100.0, Double.parseDouble(patient.get("amount_due")), 0.001);
    }

    @Test
    public void editedTestPriceAndDiscountAreSavedAndPrintedConsistently() throws Exception {
        PatientService.PanelOrder order = new PatientService.PanelOrder();
        order.panelId = 1;
        order.price = 200.0;
        order.discount_applied = 10.0;
        PatientService.PanelOrder secondOrder = new PatientService.PanelOrder();
        secondOrder.panelId = 2;
        secondOrder.price = 1.05;
        secondOrder.discount_applied = 50.0;

        PatientService.CreatePatientRequest request = new PatientService.CreatePatientRequest();
        request.name = "Billing Test";
        request.created_by = 1;
        request.amount_paid = 20.0;
        request.priority = "Routine";
        request.order_panels = java.util.Arrays.asList(order, secondOrder);
        PatientService.CreatePatientResponse response = PatientService.updatePatient("P-1", request);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);

        Map<String, String> patient = PatientService.getPatientById("P-1");
        assertEquals(180.53, Double.parseDouble(patient.get("total_amount")), 0.001);
        assertEquals(160.53, Double.parseDouble(patient.get("amount_due")), 0.001);

        String invoiceText = invoiceText();
        assertTrue(invoiceText, invoiceText.contains("180.53"));
        assertTrue(invoiceText, invoiceText.contains("0.53"));
    }

    @Test
    public void newPatientOrderUsesManualPriceForDiscountBillingAndInvoice() throws Exception {
        PatientService.PanelOrder order = new PatientService.PanelOrder();
        order.panelId = 1;
        order.price = 125.0;
        order.discount_applied = 20.0;

        PatientService.CreatePatientRequest request = new PatientService.CreatePatientRequest();
        request.name = "New Billing Test";
        request.created_by = 1;
        request.patient_serial = "987654";
        request.order_panels = java.util.Collections.singletonList(order);
        PatientService.CreatePatientResponse response = PatientService.createPatient(request);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);

        @SuppressWarnings("unchecked")
        Map<String, Object> createdPatient = (Map<String, Object>) response.createdObjects.get("patient");
        String patientId = (String) createdPatient.get("id");
        Map<String, String> patient = PatientService.getPatientById(patientId);
        assertEquals(100.0, Double.parseDouble(patient.get("total_amount")), 0.001);

        String invoiceText = invoiceText(patientId);
        assertTrue(invoiceText, invoiceText.contains("100.00"));
    }

    @Test
    public void updatingPaymentCannotChangeTheTestOrderTotal() throws Exception {
        PatientService.recalculatePatientBilling(testConnection, "P-1", 0);
        String remarks = "Revised bill\nReviewed by \"Lab\"";
        PatientService.updatePatientPayment("P-1", 20.0, remarks);

        Map<String, String> patient = PatientService.getPatientById("P-1");
        assertEquals(100.0, Double.parseDouble(patient.get("total_amount")), 0.001);
        assertEquals(20.0, Double.parseDouble(patient.get("amount_paid")), 0.001);
        assertEquals(80.0, Double.parseDouble(patient.get("amount_due")), 0.001);
        assertEquals(remarks, patient.get("payment_remarks"));

        assertTrue(invoiceText(), invoiceText().contains("100.00"));
    }

    @Test
    public void paymentRemarksJsonParsingPreservesQuotesAndLineBreaks() throws Exception {
        java.lang.reflect.Method extractJsonString = PatientHandler.class.getDeclaredMethod(
                "extractJsonString", String.class, String.class);
        extractJsonString.setAccessible(true);
        String parsed = (String) extractJsonString.invoke(
                new PatientHandler(),
                "{\"payment_remarks\":\"First line\\nSecond line with \\\"quoted\\\" text\"}",
                "payment_remarks");

        assertEquals("First line\nSecond line with \"quoted\" text", parsed);
    }

    @Test
    public void patientSearchMatchesPhoneNumberWithOrWithoutFormatting() throws Exception {
        try (Statement statement = testConnection.createStatement()) {
            statement.execute("INSERT INTO patients (id, name, contact_phone, created_by) " +
                    "VALUES ('P-2', 'Phone Patient', '+91 98765-43210', 1)");
        }

        String exactPhoneResults = PatientService.searchPatientsJson("9876543210", null, null, null);
        assertTrue(exactPhoneResults, exactPhoneResults.contains("\"id\":\"P-2\""));
        String partialPhoneResults = PatientService.searchPatientsJson("98765", null, null, null);
        assertTrue(partialPhoneResults, partialPhoneResults.contains("\"id\":\"P-2\""));
    }

    @Test
    public void patientNamesAreStoredInUppercaseAndReceiptUsesLabProfile() throws Exception {
        PatientService.CreatePatientRequest request = new PatientService.CreatePatientRequest();
        request.name = "MiXeD Case Patient";
        request.created_by = 1;
        request.amount_paid = 0.0;
        request.order_panels = java.util.Collections.emptyList();
        PatientService.CreatePatientResponse response = PatientService.updatePatient("P-1", request);
        assertTrue(response.validationResult.errors.toString(), response.validationResult.valid);
        assertEquals("MIXED CASE PATIENT", PatientService.getPatientById("P-1").get("name"));

        ByteArrayOutputStream logoOutput = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", logoOutput);
        byte[] logo = logoOutput.toByteArray();
        LabProfileService.updateLabProfile(1, "Billing Lab", "REG-12345", "Test Address", "1234567890",
                null, null, null, null, null, "Active", null, null, false, logo, "image/png", false);

        String receiptText = invoiceText();
        assertTrue(receiptText, receiptText.contains("REG. NO: REG-12345"));
        byte[] invoice = PatientService.generateInvoicePdf("P-1");
        try (PDDocument document = PDDocument.load(invoice)) {
            assertTrue(document.getPage(0).getResources().getXObjectNames().iterator().hasNext());
        }
    }

    @Test
    public void orderRequestParserPreservesManualPriceAndDiscount() throws Exception {
        java.lang.reflect.Method extractOrderPanels = PatientHandler.class.getDeclaredMethod(
                "extractOrderPanels", String.class, String.class);
        extractOrderPanels.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.List<PatientService.PanelOrder> orders = (java.util.List<PatientService.PanelOrder>) extractOrderPanels
                .invoke(new PatientHandler(),
                        "{\"order_panels\":[{\"panel_id\":1,\"price\":250.50,\"discount_applied\":12}]}",
                        "order_panels");

        assertEquals(1, orders.size());
        assertEquals(250.50, orders.get(0).price, 0.001);
        assertEquals(12.0, orders.get(0).discount_applied, 0.001);
    }

    private String invoiceText() throws Exception {
        return invoiceText("P-1");
    }

    private String invoiceText(String patientId) throws Exception {
        byte[] invoice = PatientService.generateInvoicePdf(patientId);
        try (PDDocument document = PDDocument.load(invoice)) {
            return new PDFTextStripper().getText(document);
        }
    }
}
