package labreport.auth;

import labreport.db.DatabaseManager;
import labreport.logging.AppLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

public class LabProfileService {

    private static final Logger log = AppLogger.getLogger();

    public static Map<String, String> getLabProfile(int labId) {
        try {
            Connection conn = DatabaseManager.getConnection();

            PreparedStatement stmt = conn.prepareStatement(
                    "SELECT lab_id, lab_name, registration_number, address, contact_number, email, website, director_name, license_number, accreditation, status, signature_image, signature_mime_type, logo_image, logo_mime_type FROM lab_profile WHERE lab_id = ?");

            stmt.setInt(1, labId);
            ResultSet rs = stmt.executeQuery();
            log.info("Result"+rs);
            Map<String, String> profile = new HashMap<>();
            if (rs.next()) {
                log.info("Lab profile found for lab_id: " + labId);
                profile.put("lab_id", String.valueOf(rs.getInt("lab_id")));
                profile.put("lab_name", rs.getString("lab_name"));
                profile.put("registration_number", rs.getString("registration_number"));
                profile.put("address", rs.getString("address"));
                profile.put("contact_number", rs.getString("contact_number"));
                profile.put("email", rs.getString("email"));
                profile.put("website", rs.getString("website"));
                profile.put("director_name", rs.getString("director_name"));
                profile.put("license_number", rs.getString("license_number"));
                profile.put("accreditation", rs.getString("accreditation"));
                profile.put("status", rs.getString("status"));
                byte[] signatureImage = rs.getBytes("signature_image");
                if (signatureImage != null && signatureImage.length > 0) {
                    profile.put("signature_image", Base64.getEncoder().encodeToString(signatureImage));
                    profile.put("signature_mime_type", rs.getString("signature_mime_type"));
                }
                byte[] logoImage = rs.getBytes("logo_image");
                if (logoImage != null && logoImage.length > 0) {
                    profile.put("logo_image", Base64.getEncoder().encodeToString(logoImage));
                    profile.put("logo_mime_type", rs.getString("logo_mime_type"));
                }
            }
            log.info("Lab profile fetched for lab_id: " + labId);
            return profile;

        } catch (Exception e) {
            log.severe("Failed to fetch lab profile: " + e.getMessage());
            throw new RuntimeException(e);
        }
    }

    public static boolean updateLabProfile(int labId, String labName, String registrationNumber, String address,
            String contactNumber, String email, String website, String directorName, String licenseNumber,
            String accreditation, String status) {
        return updateLabProfile(labId, labName, registrationNumber, address, contactNumber, email, website,
                directorName, licenseNumber, accreditation, status, null, null, false);
    }

    public static boolean updateLabProfile(int labId, String labName, String registrationNumber, String address,
            String contactNumber, String email, String website, String directorName, String licenseNumber,
            String accreditation, String status, byte[] signatureImage, String signatureMimeType,
            boolean removeSignature) {
        return updateLabProfile(labId, labName, registrationNumber, address, contactNumber, email, website,
                directorName, licenseNumber, accreditation, status, signatureImage, signatureMimeType,
                removeSignature, null, null, false);
    }

    public static boolean updateLabProfile(int labId, String labName, String registrationNumber, String address,
            String contactNumber, String email, String website, String directorName, String licenseNumber,
            String accreditation, String status, byte[] signatureImage, String signatureMimeType,
            boolean removeSignature, byte[] logoImage, String logoMimeType, boolean removeLogo) {
        try {
            Connection conn = DatabaseManager.getConnection();

            // Check if lab profile exists
            PreparedStatement checkStmt = conn.prepareStatement(
                    "SELECT COUNT(*) FROM lab_profile WHERE lab_id = ?");
            checkStmt.setInt(1, labId);
            ResultSet rs = checkStmt.executeQuery();
            boolean exists = rs.next() && rs.getInt(1) > 0;

            if (exists) {
                // Update existing record
                PreparedStatement updateStmt = conn.prepareStatement(
                        "UPDATE lab_profile SET lab_name = ?, registration_number = ?, address = ?, contact_number = ?, email = ?, website = ?, director_name = ?, license_number = ?, accreditation = ?, status = ?, updated_at = ?, signature_image = CASE WHEN ? = 1 THEN NULL WHEN ? IS NOT NULL THEN ? ELSE signature_image END, signature_mime_type = CASE WHEN ? = 1 THEN NULL WHEN ? IS NOT NULL THEN ? ELSE signature_mime_type END, logo_image = CASE WHEN ? = 1 THEN NULL WHEN ? IS NOT NULL THEN ? ELSE logo_image END, logo_mime_type = CASE WHEN ? = 1 THEN NULL WHEN ? IS NOT NULL THEN ? ELSE logo_mime_type END WHERE lab_id = ?");

                updateStmt.setString(1, labName);
                updateStmt.setString(2, registrationNumber);
                updateStmt.setString(3, address);
                updateStmt.setString(4, contactNumber);
                updateStmt.setString(5, email);
                updateStmt.setString(6, website);
                updateStmt.setString(7, directorName);
                updateStmt.setString(8, licenseNumber);
                updateStmt.setString(9, accreditation);
                updateStmt.setString(10, status);
                updateStmt.setString(11, LocalDateTime.now().toString());
                updateStmt.setInt(12, removeSignature ? 1 : 0);
                updateStmt.setBytes(13, signatureImage);
                updateStmt.setBytes(14, signatureImage);
                updateStmt.setInt(15, removeSignature ? 1 : 0);
                updateStmt.setString(16, signatureMimeType);
                updateStmt.setString(17, signatureMimeType);
                updateStmt.setInt(18, removeLogo ? 1 : 0);
                updateStmt.setBytes(19, logoImage);
                updateStmt.setBytes(20, logoImage);
                updateStmt.setInt(21, removeLogo ? 1 : 0);
                updateStmt.setString(22, logoMimeType);
                updateStmt.setString(23, logoMimeType);
                updateStmt.setInt(24, labId);

                int rowsAffected = updateStmt.executeUpdate();
                log.info("Lab profile updated for lab_id: " + labId + ", rows affected: " + rowsAffected);
                return true;

            } else {
                // Insert new record
                PreparedStatement insertStmt = conn.prepareStatement(
                        "INSERT INTO lab_profile (lab_id, lab_name, registration_number, address, contact_number, email, website, director_name, license_number, accreditation, status, updated_at, signature_image, signature_mime_type, logo_image, logo_mime_type) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");

                insertStmt.setInt(1, labId);
                insertStmt.setString(2, labName);
                insertStmt.setString(3, registrationNumber);
                insertStmt.setString(4, address);
                insertStmt.setString(5, contactNumber);
                insertStmt.setString(6, email);
                insertStmt.setString(7, website);
                insertStmt.setString(8, directorName);
                insertStmt.setString(9, licenseNumber);
                insertStmt.setString(10, accreditation);
                insertStmt.setString(11, status);
                insertStmt.setString(12, LocalDateTime.now().toString());
                insertStmt.setBytes(13, removeSignature ? null : signatureImage);
                insertStmt.setString(14, removeSignature ? null : signatureMimeType);
                insertStmt.setBytes(15, removeLogo ? null : logoImage);
                insertStmt.setString(16, removeLogo ? null : logoMimeType);

                int rowsAffected = insertStmt.executeUpdate();
                log.info("Lab profile created for lab_id: " + labId + ", rows affected: " + rowsAffected);
                return true;
            }

        } catch (Exception e) {
            log.severe("Failed to update lab profile: " + e.getMessage());
            throw new RuntimeException(e);
        }
    }
}
