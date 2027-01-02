package labreport.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import labreport.db.DatabaseManager;

public class TestEntryComponentPersistenceTest {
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
            statement.execute("CREATE TABLE test_order (" +
                    "id INTEGER PRIMARY KEY, patient_id TEXT, panel_id INTEGER, panel_name TEXT, " +
                    "sample_collected_at TEXT, notes TEXT, status TEXT, created_at TEXT, " +
                    "commission_percent REAL, discount_applied REAL, price_override REAL)");
            statement.execute("CREATE TABLE panels (" +
                    "panel_id INTEGER PRIMARY KEY, panel_name TEXT, category_name TEXT, price REAL, " +
                    "category_id INTEGER, description TEXT)");
            statement.execute("CREATE TABLE categories (" +
                    "category_id INTEGER PRIMARY KEY, category_name TEXT, description TEXT, " +
                    "rank REAL NOT NULL DEFAULT 1000, status TEXT)");
            statement.execute("CREATE TABLE components (" +
                    "component_id INTEGER PRIMARY KEY, panel_name TEXT, component_name TEXT, unit TEXT, " +
                    "normal_range TEXT, remarks TEXT, ageRange TEXT, gender TEXT, status TEXT, panel_id INTEGER, " +
                    "created_at TEXT, formula TEXT)");
            statement.execute("CREATE TABLE component_keywords (" +
                    "component_id INTEGER NOT NULL, keyword TEXT NOT NULL COLLATE NOCASE, position INTEGER NOT NULL, " +
                    "PRIMARY KEY(component_id, keyword))");
            statement.execute("CREATE TABLE test_order_component (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, test_order_id INTEGER, component_id INTEGER, " +
                    "component_name TEXT, unit TEXT, reference_range TEXT, result_value TEXT, flag TEXT, " +
                    "created_at TEXT, updated_at TEXT)");
            statement.execute("INSERT INTO panels VALUES (1, 'Panel A', 'Category A', 100, 2, " +
                    "'Panel description' || char(10) || 'continued')");
            statement.execute("INSERT INTO categories VALUES (2, 'Category A', " +
                    "'Category description' || char(10) || 'continued', 30, 'Active')");
            statement.execute("INSERT INTO test_order VALUES (15, 'P-1', 1, 'Panel A', NULL, " +
                    "'Test notes' || char(10) || 'continued', 'Pending', " +
                    "'2026-12-31', 0, 0, NULL)");
            statement.execute("INSERT INTO components " +
                    "(component_id, component_name, unit, normal_range, remarks, ageRange, gender, status, panel_id) VALUES " +
                    "(7, 'Sodium', 'mmol/L', '135-145', '', '18-100', 'All', 'Active', 1)");
            statement.execute("INSERT INTO components " +
                    "(component_id, component_name, unit, normal_range, remarks, ageRange, gender, status, panel_id) VALUES " +
                    "(8, 'Sodium — Urine', 'mmol/L', '0-20', '', '18-100', 'All', 'Active', 1)");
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
    public void newAndExistingComponentResultsSaveAndLoadWithTheirMasterIds() throws Exception {
        List<Map<String, String>> panelComponents = PanelService.getComponentsByPanel(1);
        assertTrue(panelComponents.toString(), panelComponents.stream()
                .anyMatch(component -> "7".equals(component.get("component_id"))));
        assertEquals("", panelComponents.get(0).get("keywords"));

        TestOrderComponentService.saveComponentResult(
                15, 0, 7, "Sodium", "mmol/L", "135-145", "140", "Normal");

        int parentRowId = findResultRowId("Sodium");
        assertTrue(parentRowId > 0);
        TestOrderComponentService.saveComponentResult(
                15, parentRowId, 7, "Sodium", "mmol/L", "135-145", "142", "High");
        TestOrderComponentService.saveComponentResult(
                15, 0, 8, "Sodium — Urine", "mmol/L", "0-20", "12", "Normal");

        String testOrders = PatientService.getPatientTestOrdersJson("P-1");
        assertTrue(testOrders, testOrders.contains("\"component_id\":7"));
        assertTrue(testOrders, testOrders.contains("\"result_value\":\"142\""));
        assertTrue(testOrders, testOrders.contains("\"component_name\":\"Sodium — Urine\""));
        assertTrue(testOrders, testOrders.contains("\"result_value\":\"12\""));
        assertTrue(testOrders, testOrders.contains("\"panelDescription\":\"Panel description\\ncontinued\""));
        assertTrue(testOrders, testOrders.contains("\"categoryDescription\":\"Category description\\ncontinued\""));
        assertTrue(testOrders, testOrders.contains("\"categoryRank\":30.0"));
        assertTrue(testOrders, testOrders.contains("\"notes\":\"Test notes\\ncontinued\""));
        assertEquals(2, countResultRows());
    }

    @Test
    public void componentKeywordsAreTrimmedDeduplicatedAndReturnedInEntryOrder() {
        PanelService.addComponent("Panel A", "Appearance", "0-200", "All", "", "", "", "Active", 1,
                java.util.Arrays.asList("  Clear  ", "Cloudy", "clear", "", "  "));

        List<Map<String, String>> components = PanelService.getComponentsByPanel(1);
        Map<String, String> addedComponent = components.stream()
                .filter(component -> "Appearance".equals(component.get("component_name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Added component was not returned"));
        assertEquals("Clear\nCloudy", addedComponent.get("keywords"));
        assertEquals("[\"Clear\",\"Cloudy\"]", addedComponent.get("keywords_json"));
    }

    @Test
    public void multilineResultKeywordIsPreservedAsOneSuggestion() {
        String multilineKeyword = "Culture result:\nNo growth after 48 hours";
        PanelService.addComponent("Panel A", "Culture", "0-200", "All", "", "", "", "Active", 1,
                java.util.Collections.singletonList(multilineKeyword));

        List<Map<String, String>> components = PanelService.getComponentsByPanel(1);
        Map<String, String> addedComponent = components.stream()
                .filter(component -> "Culture".equals(component.get("component_name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Added component was not returned"));
        assertEquals(multilineKeyword, addedComponent.get("keywords"));
        assertEquals("[\"Culture result:\\nNo growth after 48 hours\"]", addedComponent.get("keywords_json"));
    }

    @Test
    public void componentWithoutKeywordsReturnsAnEmptyKeywordValue() {
        PanelService.addComponent("Panel A", "Comment", "0-200", "All", "", "", "", "Active", 1,
                java.util.Collections.<String>emptyList());

        List<Map<String, String>> components = PanelService.getComponentsByPanel(1);
        Map<String, String> addedComponent = components.stream()
                .filter(component -> "Comment".equals(component.get("component_name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Added component was not returned"));
        assertEquals("", addedComponent.get("keywords"));
        assertEquals("[]", addedComponent.get("keywords_json"));
    }

    @Test
    public void componentFormulaIsPersistedAndReturnedWithPanelSubtests() {
        PanelService.addComponent("Panel A", "Calculated Sodium", "0-200", "All", "mmol/L", "0-200", "",
                "Active", 1, java.util.Collections.<String>emptyList(), "[Sodium] + [Sodium — Urine]");

        Map<String, String> calculated = PanelService.getComponentsByPanel(1).stream()
                .filter(component -> "Calculated Sodium".equals(component.get("component_name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Calculated component was not returned"));
        assertEquals("[Sodium] + [Sodium — Urine]", calculated.get("formula"));
    }

    @Test
    public void existingComponentFormulaCanBeUpdatedAndCleared() {
        assertTrue(PanelService.updateComponentFormula(7, "[Sodium — Urine] * 2"));

        Map<String, String> sodium = PanelService.getComponentsByPanel(1).stream()
                .filter(component -> "Sodium".equals(component.get("component_name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Existing component was not returned"));
        assertEquals("[Sodium — Urine] * 2", sodium.get("formula"));
        assertTrue(PanelService.updateComponentFormula(7, ""));
        assertNull(PanelService.getComponentsByPanel(1).stream()
                .filter(component -> "Sodium".equals(component.get("component_name")))
                .findFirst().get().get("formula"));
    }

    @Test
    public void formulaCannotBeAssignedToComponentWithoutNormalRange() {
        PanelService.addComponent("Panel A", "Text Result", "0-200", "All", "", "", "", "Active", 1);
        int componentId = PanelService.getComponentsByPanel(1).stream()
                .filter(component -> "Text Result".equals(component.get("component_name")))
                .findFirst()
                .map(component -> Integer.parseInt(component.get("component_id")))
                .orElseThrow(() -> new AssertionError("Text component was not returned"));

        assertFalse(PanelService.updateComponentFormula(componentId, "[Sodium] + 1"));
    }

    @Test
    public void reportTestOrdersFollowCategoryRankAndUseNameAsTieBreaker() throws Exception {
        try (Statement statement = testConnection.createStatement()) {
            statement.execute("INSERT INTO categories (category_id, category_name, rank, status) VALUES " +
                    "(3, 'Zeta', 5, 'Active'), (4, 'Alpha', 5, 'Active'), (5, 'Middle', 20, 'Active')");
            statement.execute("INSERT INTO categories (category_id, category_name, status) VALUES " +
                    "(6, 'Legacy', 'Active')");
            statement.execute("INSERT INTO panels " +
                    "(panel_id, panel_name, category_name, price, category_id, description) VALUES " +
                    "(2, 'Zeta test', 'Zeta', 10, 3, NULL), " +
                    "(3, 'Alpha test', 'Alpha', 10, 4, NULL), " +
                    "(4, 'Middle test', 'Middle', 10, 5, NULL), " +
                    "(5, 'Legacy test', 'Legacy', 10, 6, NULL)");
            statement.execute("INSERT INTO test_order " +
                    "(id, patient_id, panel_id, panel_name, status, commission_percent, discount_applied) VALUES " +
                    "(16, 'P-1', 2, 'Zeta test', 'Pending', 0, 0), " +
                    "(17, 'P-1', 5, 'Legacy test', 'Pending', 0, 0), " +
                    "(18, 'P-1', 3, 'Alpha test', 'Pending', 0, 0), " +
                    "(19, 'P-1', 4, 'Middle test', 'Pending', 0, 0)");
        }

        String testOrders = PatientService.getPatientTestOrdersJson("P-1");
        int alphaIndex = testOrders.indexOf("\"categoryName\":\"Alpha\"");
        int zetaIndex = testOrders.indexOf("\"categoryName\":\"Zeta\"");
        int middleIndex = testOrders.indexOf("\"categoryName\":\"Middle\"");
        int existingIndex = testOrders.indexOf("\"categoryName\":\"Category A\"");
        int legacyIndex = testOrders.indexOf("\"categoryName\":\"Legacy\"");
        assertTrue(testOrders, alphaIndex >= 0);
        assertTrue(testOrders, alphaIndex < zetaIndex);
        assertTrue(testOrders, zetaIndex < middleIndex);
        assertTrue(testOrders, middleIndex < existingIndex);
        assertTrue(testOrders, existingIndex < legacyIndex);
        assertTrue(testOrders, testOrders.contains("\"categoryName\":\"Legacy\",\"categoryDescription\":\"\"," +
                "\"categoryRank\":1000.0"));

        List<Map<String, String>> categories = CategoryService.getAllCategories();
        assertEquals("Alpha", categories.get(0).get("category_name"));
        assertEquals("5.0", categories.get(0).get("rank"));
        assertEquals("Zeta", categories.get(1).get("category_name"));
    }

    private int findResultRowId(String componentName) throws Exception {
        try (PreparedStatement statement = testConnection.prepareStatement(
                "SELECT id FROM test_order_component WHERE component_name = ?")) {
            statement.setString(1, componentName);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getInt("id");
            }
        }
    }

    private int countResultRows() throws Exception {
        try (Statement statement = testConnection.createStatement();
                ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM test_order_component")) {
            assertTrue(result.next());
            return result.getInt(1);
        }
    }
}
