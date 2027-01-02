package labreport.web;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpContext;
import labreport.config.AppConfig;
import labreport.server.AuthFilter;
import labreport.server.CorsFilter;
import labreport.server.ExternalFileHandler;
import labreport.server.StaticFileHandler;

import java.io.File;

import java.util.Arrays;
import java.util.List;

public final class StaticRouteRegistry {

    private StaticRouteRegistry() {
        // prevent instantiation
    }

    public static void register(HttpServer server) {

        // 1️⃣ Public routes (no authentication)
        registerPublic(server, Arrays.asList(
                "/app.html",
                "/login.html",
                "/styles.css",
                "/js/formula-calculator.js",
                "/js/sort-selects.js"));

        // 2️⃣ Protected routes (authentication required)
        registerProtected(server, Arrays.asList(
                // Masters
                "/master/lab.html",
                "/master/test-list.html",
                "/master/test-edit.html",
                "/master/doctor.html",
                "/master/doctor-edit.html",
                "/master/category.html",
                "/master/test-details.html",
                "/master/new-component.html",

                // Patients
                "/patient/patient-dashboard.html",
                "/patient/patient-edit.html",
                "/patient/patient-list.html",
                "/patient/patient-details.html",
                "/patient/patient-test-entry.html",

                // Reports
                "/report/preview.html",
                "/report/print.html",

                // Search
                "/search.html",

                // Settlement
                "/settlement.html",
                "/report/print.html"));

        // Report template is served from an external file (not bundled in the JAR)
        File templateFile = new File(AppConfig.getReportPath(), "report-preview.html");
        HttpContext templateCtx = server.createContext(
                "/report-preview.html",
                new ExternalFileHandler(templateFile));
        templateCtx.getFilters().add(new CorsFilter());
        templateCtx.getFilters().add(new AuthFilter());
    }

    /* ---------------- INTERNAL HELPERS ---------------- */

    private static void registerPublic(HttpServer server, List<String> routes) {
        for (String route : routes) {
            HttpContext ctx = server.createContext(
                    route,
                    new StaticFileHandler("/web" + route));
            ctx.getFilters().add(new CorsFilter());
        }
    }

    private static void registerProtected(HttpServer server, List<String> routes) {
        for (String route : routes) {
            HttpContext ctx = server.createContext(
                    route,
                    new StaticFileHandler("/web" + route));
            ctx.getFilters().add(new CorsFilter());
            ctx.getFilters().add(new AuthFilter());
        }
    }
}
