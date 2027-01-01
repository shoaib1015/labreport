package labreport.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import labreport.auth.FormParser;
import labreport.auth.LabProfileService;
import labreport.logging.AppLogger;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Scanner;
import java.util.Base64;
import java.util.Iterator;
import java.util.logging.Logger;

public class LabProfileHandler implements HttpHandler {

    private static final Logger log = AppLogger.getLogger();
    private static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_IMAGE_BASE64_LENGTH = ((MAX_IMAGE_BYTES + 2) / 3) * 4;

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod().toUpperCase();

            if ("GET".equals(method)) {
                handleGet(exchange);
            } else if ("POST".equals(method)) {
                handlePost(exchange);
            } else {
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_BAD_METHOD, -1);
            }

        } catch (Exception e) {
            log.severe("Lab profile handler error: " + e.getMessage());
            exchange.sendResponseHeaders(500, -1);
        }
    }

    private void handleGet(HttpExchange exchange) throws IOException {
        try {
            Map<String, String> profile = LabProfileService.getLabProfile(1);
            log.info("Lab profile response prepared");
            String response = toJson(profile);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.getBytes(StandardCharsets.UTF_8).length);

            try (OutputStream os = exchange.getResponseBody()) {
                os.write(response.getBytes(StandardCharsets.UTF_8));
            }

            log.info("Lab profile fetched successfully");

        } catch (Exception e) {
            log.severe("Failed to get lab profile: " + e.getMessage());
            exchange.sendResponseHeaders(500, -1);
        }
    }

    private void handlePost(HttpExchange exchange) throws IOException {
        try {
            String body = readBody(exchange.getRequestBody());
            Map<String, String> params = FormParser.parse(body);

            String labName = params.get("lab_name");
            String registrationNumber = params.get("registration_number");
            String address = params.get("address");
            String contactNumber = params.get("contact_number");
            String email = params.get("email");
            String website = params.get("website");
            String directorName = params.get("director_name");
            String licenseNumber = params.get("license_number");
            String accreditation = params.get("accreditation");
            String status = params.get("status");
            String encodedSignature = params.get("signature_image");
            String signatureMimeType = params.get("signature_mime_type");
            boolean removeSignature = "true".equalsIgnoreCase(params.get("remove_signature"));
            String encodedLogo = params.get("logo_image");
            String logoMimeType = params.get("logo_mime_type");
            boolean removeLogo = "true".equalsIgnoreCase(params.get("remove_logo"));

            if (encodedSignature != null && !encodedSignature.isEmpty() && removeSignature) {
                sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST,
                        "Choose a signature image or remove the existing signature, not both");
                return;
            }
            if (encodedLogo != null && !encodedLogo.isEmpty() && removeLogo) {
                sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST,
                        "Choose a logo image or remove the existing logo, not both");
                return;
            }

            byte[] signatureImage = null;
            if (encodedSignature != null && !encodedSignature.isEmpty()) {
                if (encodedSignature.length() > MAX_IMAGE_BASE64_LENGTH) {
                    sendError(exchange, 413, "Signature image must be 2 MB or smaller");
                    return;
                }
                if (!"image/png".equals(signatureMimeType) && !"image/jpeg".equals(signatureMimeType)) {
                    sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST,
                            "Signature image must be a PNG or JPEG");
                    return;
                }
                try {
                    signatureImage = Base64.getDecoder().decode(encodedSignature);
                } catch (IllegalArgumentException e) {
                    sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST, "Signature image data is invalid");
                    return;
                }
                boolean validImage;
                try {
                    validImage = isValidImage(signatureImage, signatureMimeType);
                } catch (IOException e) {
                    validImage = false;
                }
                if (signatureImage.length == 0 || signatureImage.length > MAX_IMAGE_BYTES || !validImage) {
                    sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST,
                            "Signature image is invalid or has unsupported dimensions");
                    return;
                }
            }

            byte[] logoImage = null;
            if (encodedLogo != null && !encodedLogo.isEmpty()) {
                if (encodedLogo.length() > MAX_IMAGE_BASE64_LENGTH) {
                    sendError(exchange, 413, "Logo image must be 2 MB or smaller");
                    return;
                }
                if (!"image/png".equals(logoMimeType) && !"image/jpeg".equals(logoMimeType)) {
                    sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST,
                            "Logo image must be a PNG or JPEG");
                    return;
                }
                try {
                    logoImage = Base64.getDecoder().decode(encodedLogo);
                } catch (IllegalArgumentException e) {
                    sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST, "Logo image data is invalid");
                    return;
                }
                boolean validImage;
                try {
                    validImage = isValidImage(logoImage, logoMimeType);
                } catch (IOException e) {
                    validImage = false;
                }
                if (logoImage.length == 0 || logoImage.length > MAX_IMAGE_BYTES || !validImage) {
                    sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST,
                            "Logo image is invalid or has unsupported dimensions");
                    return;
                }
            }

            if (labName == null || labName.trim().isEmpty()) {
                sendError(exchange, HttpURLConnection.HTTP_BAD_REQUEST, "Lab name is required");
                return;
            }

            boolean success = LabProfileService.updateLabProfile(1, labName, registrationNumber, address,
                    contactNumber, email, website, directorName, licenseNumber, accreditation, status,
                    signatureImage, signatureMimeType, removeSignature, logoImage, logoMimeType, removeLogo);

            if (success) {
                String response = "{\"status\": \"success\", \"message\": \"Lab profile updated\"}";
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.getBytes(StandardCharsets.UTF_8).length);

                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(response.getBytes(StandardCharsets.UTF_8));
                }

                log.info("Lab profile updated successfully");
            } else {
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_INTERNAL_ERROR, -1);
            }

        } catch (Exception e) {
            log.severe("Failed to update lab profile: " + e.getMessage());
            exchange.sendResponseHeaders(500, -1);
        }
    }

    private String readBody(InputStream is) {
        Scanner s = new Scanner(is, StandardCharsets.UTF_8.name()).useDelimiter("\\A");
        return s.hasNext() ? s.next() : "";
    }

    private boolean isValidSignatureImage(byte[] image, String mimeType) throws IOException {
        return isValidImage(image, mimeType);
    }

    private boolean isValidImage(byte[] image, String mimeType) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(image))) {
            if (input == null) {
                return false;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return false;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName();
                if ("image/png".equals(mimeType) && !"png".equalsIgnoreCase(format)
                        || "image/jpeg".equals(mimeType) && !"jpeg".equalsIgnoreCase(format)
                                && !"jpg".equalsIgnoreCase(format)) {
                    return false;
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                return width > 0 && height > 0 && width <= 5000 && height <= 3000
                        && (long) width * height <= 5_000_000;
            } finally {
                reader.dispose();
            }
        }
    }

    private void sendError(HttpExchange exchange, int status, String message) throws IOException {
        String response = "{\"error\":\"" + escapeJson(message) + "\"}";
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private String toJson(Map<String, String> map) {
        StringBuilder sb = new StringBuilder("{");
        for (Map.Entry<String, String> entry : map.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();

            if (value == null) {
                sb.append("\"").append(key).append("\":null,");
            } else {
                sb.append("\"").append(key).append("\":\"")
                .append(escapeJson(value))
                .append("\",");
            }
        }
        if (sb.length() > 1) sb.setLength(sb.length() - 1); // remove last comma
        sb.append("}");
        return sb.toString();
    }

    private String escapeJson(String str) {
        if (str == null) return "";
        return str.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

}
