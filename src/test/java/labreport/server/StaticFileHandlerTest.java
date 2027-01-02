package labreport.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

import com.sun.net.httpserver.HttpServer;

import labreport.web.StaticRouteRegistry;

public class StaticFileHandlerTest {

    @Test
    public void newComponentPageIsRegisteredAsAProtectedRoute() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        StaticRouteRegistry.register(server);
        server.start();

        try {
            HttpURLConnection response = (HttpURLConnection) new URL(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/master/new-component.html")
                    .openConnection();
            response.setConnectTimeout(2000);
            response.setReadTimeout(2000);
            response.setInstanceFollowRedirects(false);

            assertEquals(302, response.getResponseCode());
            assertEquals("/login.html", response.getHeaderField("Location"));
            response.disconnect();
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void javascriptResourcesAreServedWithExecutableTypeAndFreshContent() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        StaticRouteRegistry.register(server);
        server.start();

        try {
            HttpURLConnection response = (HttpURLConnection) new URL(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/js/sort-selects.js")
                    .openConnection();
            response.setConnectTimeout(2000);
            response.setReadTimeout(2000);

            assertTrue(response.getContentType(), response.getContentType().startsWith("application/javascript"));
            assertTrue(response.getHeaderField("Cache-Control").contains("no-store"));

            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream input = response.getInputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    body.write(buffer, 0, count);
                }
            }
            assertTrue(new String(body.toByteArray(), StandardCharsets.UTF_8)
                    .contains("Click to choose or type to search"));
            response.disconnect();
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void formulaCalculatorScriptIsRegisteredAndServed() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        StaticRouteRegistry.register(server);
        server.start();

        try {
            HttpURLConnection response = (HttpURLConnection) new URL(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/js/formula-calculator.js")
                    .openConnection();
            response.setConnectTimeout(2000);
            response.setReadTimeout(2000);

            assertEquals(200, response.getResponseCode());
            assertTrue(response.getContentType(), response.getContentType().startsWith("application/javascript"));
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream input = response.getInputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    body.write(buffer, 0, count);
                }
            }
            assertTrue(new String(body.toByteArray(), StandardCharsets.UTF_8)
                    .contains("root.FormulaCalculator = factory()"));
            response.disconnect();
        } finally {
            server.stop(0);
        }
    }
}
