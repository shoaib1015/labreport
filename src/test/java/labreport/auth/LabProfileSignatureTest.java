package labreport.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Base64;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import labreport.db.DatabaseManager;
import labreport.server.LabProfileHandler;

public class LabProfileSignatureTest {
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
            statement.execute("CREATE TABLE lab_profile (" +
                    "lab_id INTEGER PRIMARY KEY, lab_name TEXT NOT NULL, registration_number TEXT, address TEXT, " +
                    "contact_number TEXT, email TEXT, website TEXT, director_name TEXT, license_number TEXT, " +
                    "accreditation TEXT, status TEXT, updated_at TEXT, signature_image BLOB, " +
                    "signature_mime_type TEXT, logo_image BLOB, logo_mime_type TEXT)");
            statement.execute("INSERT INTO lab_profile (lab_id, lab_name, status) VALUES (1, 'Test Lab', 'Active')");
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
    public void savesAndClearsSignatureWithoutErasingItOnOtherProfileUpdates() {
        byte[] signature = new byte[] { 1, 2, 3, 4 };
        assertTrue(updateProfile(signature, "image/png", false));
        assertEquals(Base64.getEncoder().encodeToString(signature),
                LabProfileService.getLabProfile(1).get("signature_image"));

        assertTrue(updateProfile(null, null, false));
        Map<String, String> unchanged = LabProfileService.getLabProfile(1);
        assertEquals(Base64.getEncoder().encodeToString(signature), unchanged.get("signature_image"));
        assertEquals("image/png", unchanged.get("signature_mime_type"));

        assertTrue(updateProfile(null, null, true));
        Map<String, String> removed = LabProfileService.getLabProfile(1);
        assertFalse(removed.containsKey("signature_image"));
        assertFalse(removed.containsKey("signature_mime_type"));
    }

    @Test
    public void savesAndClearsLogoWithoutErasingItOnOtherProfileUpdates() {
        byte[] logo = new byte[] { 5, 6, 7, 8 };
        assertTrue(updateLogoProfile(logo, "image/png", false));
        assertEquals(Base64.getEncoder().encodeToString(logo),
                LabProfileService.getLabProfile(1).get("logo_image"));

        assertTrue(updateProfile(null, null, false));
        Map<String, String> unchanged = LabProfileService.getLabProfile(1);
        assertEquals(Base64.getEncoder().encodeToString(logo), unchanged.get("logo_image"));
        assertEquals("image/png", unchanged.get("logo_mime_type"));

        assertTrue(updateLogoProfile(null, null, true));
        Map<String, String> removed = LabProfileService.getLabProfile(1);
        assertFalse(removed.containsKey("logo_image"));
        assertFalse(removed.containsKey("logo_mime_type"));
    }

    @Test
    public void formParserPreservesBase64Padding() throws Exception {
        Map<String, String> fields = FormParser.parse("signature_image=YWJjZA%3D%3D&signature_mime_type=image%2Fpng");
        assertEquals("YWJjZA==", fields.get("signature_image"));
        assertEquals("image/png", fields.get("signature_mime_type"));
    }

    @Test
    public void acceptsValidPngSignatureAndRejectsInvalidImageBytes() throws Exception {
        java.lang.reflect.Method validateImage = LabProfileHandler.class.getDeclaredMethod(
                "isValidSignatureImage", byte[].class, String.class);
        validateImage.setAccessible(true);
        LabProfileHandler handler = new LabProfileHandler();
        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/ScL/nwAAAABJRU5ErkJggg==");

        assertTrue((Boolean) validateImage.invoke(handler, png, "image/png"));
        assertFalse((Boolean) validateImage.invoke(handler, new byte[] { 1, 2, 3 }, "image/png"));
    }

    private boolean updateProfile(byte[] signature, String mimeType, boolean remove) {
        return LabProfileService.updateLabProfile(
                1, "Test Lab", null, null, null, null, null, null, null, null, "Active",
                signature, mimeType, remove);
    }

    private boolean updateLogoProfile(byte[] logo, String mimeType, boolean removeLogo) {
        return LabProfileService.updateLabProfile(
                1, "Test Lab", null, null, null, null, null, null, null, null, "Active",
                null, null, false, logo, mimeType, removeLogo);
    }
}
