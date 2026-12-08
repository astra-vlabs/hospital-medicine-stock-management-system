package org.hospital;

import static org.hospital.Database.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DemoDatasetTest {
  @TempDir static Path folder;
  static Database.ConnectionFactory factory;
  static StockService service;
  static LocalDate today = LocalDate.now();

  @BeforeAll
  static void connect() throws Exception {
    // The same seed the application loads into a new database when database.demo=true.
    factory = Database.sqlite(folder.resolve("demo.db"));
    Database.initialize(factory, true);
    try (var c = factory.open()) {
      assertEquals(
          4,
          ((Number) query(c, "SELECT COUNT(*) AS n FROM app_user WHERE must_change=1").get(0).get("n"))
              .intValue(),
          "Demo accounts must change their password at first sign-in");
      update(c, "UPDATE app_user SET must_change=0");
    }
    service = new StockService(factory);
    service.login("sysadmin", "DemoHospital2026!");
  }

  @Test
  @Order(1)
  void completeDatasetBalancesAlertsAndDeliveryMatching() throws Exception {
    try (var c = factory.open()) {
      for (var entry :
          Map.of(
                  "medicine",
                  12,
                  "supplier",
                  5,
                  "batch",
                  22,
                  "receipt",
                  22,
                  "stock_issue",
                  24,
                  "movement",
                  50,
                  "requisition",
                  12,
                  "stock_count",
                  3,
                  "supplier_review",
                  10,
                  "app_user",
                  4)
              .entrySet())
        assertEquals(
            entry.getValue(),
            ((Number) query(c, "SELECT COUNT(*) AS n FROM " + entry.getKey()).get(0).get("n"))
                .intValue(),
            entry.getKey());
      assertTrue(
          query(
                  c,
                  "SELECT b.id FROM batch b LEFT JOIN movement m ON m.batch_id=b.id GROUP BY"
                      + " b.id,b.quantity HAVING b.quantity<>COALESCE(SUM(m.quantity),0)")
              .isEmpty());
      assertTrue(
          query(
                  c,
                  "SELECT r.id FROM requisition r LEFT JOIN receipt d ON d.requisition_id=r.id"
                      + " GROUP BY r.id,r.delivered HAVING"
                      + " r.delivered<>COALESCE(SUM(d.quantity),0)")
              .isEmpty());
      assertTrue(
          query(
                  c,
                  "SELECT i.id FROM stock_issue i LEFT JOIN movement m ON m.reference=i.reference"
                      + " AND m.type='ISSUE' GROUP BY i.id,i.quantity HAVING"
                      + " i.quantity<>-COALESCE(SUM(m.quantity),0)")
              .isEmpty());
    }
    assertEquals(
        12192,
        service.stock().stream().mapToLong(r -> ((Number) r.get("available")).longValue()).sum());
    assertEquals(
        12204,
        service.stock().stream().mapToLong(r -> ((Number) r.get("on_hand")).longValue()).sum());
    var alerts = service.alerts();
    assertEquals(3, alerts.stream().filter(r -> r.get("type").equals("LOW STOCK")).count());
    assertEquals(3, alerts.stream().filter(r -> r.get("type").equals("EXPIRING")).count());
    assertEquals(1, alerts.stream().filter(r -> r.get("type").equals("EXPIRED / HOLD")).count());
    assertEquals(
        5,
        service.requisitions().stream().filter(r -> !r.get("status").equals("FULFILLED")).count());
  }

  @Test
  @Order(2)
  void usefulReportsExportAndClosingBalancesAgree() throws Exception {
    var stock = service.report("Stock", today.minusDays(60), today);
    Map<String, Long> balances = new HashMap<>();
    service
        .stock()
        .forEach(
            r -> balances.put((String) r.get("code"), ((Number) r.get("on_hand")).longValue()));
    stock.forEach(
        r -> assertEquals(balances.get(r.get("code")), ((Number) r.get("closing")).longValue()));
    assertTrue(service.report("Consumption", today.minusDays(60), today).size() >= 12);
    assertFalse(service.report("Consumption", today.withDayOfMonth(1), today).isEmpty());
    assertEquals(3, service.report("Variance", today.minusDays(60), today).size());
    var suppliers = service.report("Supplier", today.minusDays(60), today);
    assertEquals(5, suppliers.size());
    assertTrue(
        suppliers.stream()
            .allMatch(
                r ->
                    r.get("order_accuracy_percent") != null
                        && r.get("price_variance_percent") != null));
    assertTrue(suppliers.stream().map(r -> r.get("on_time_percent")).distinct().count() > 1);
    Path dir = Path.of("target/demo-reports");
    Files.createDirectories(dir);
    for (String type : List.of("Stock", "Consumption", "Variance", "Supplier", "Expiry")) {
      var rows =
          service.report(
              type, today.minusDays(60), type.equals("Expiry") ? today.plusDays(30) : today);
      assertFalse(rows.isEmpty());
      PdfReports.export(
          dir.resolve(type.toLowerCase() + "-report.pdf"),
          type + " report",
          "Fictional academic demo",
          rows);
    }
    PdfReports.export(
        dir.resolve("movement-report.pdf"),
        "Stock movement",
        "Fictional academic demo",
        service.movements());
    PdfReports.export(
        dir.resolve("low-stock-report.pdf"),
        "Low stock",
        "Fictional academic demo",
        service.alerts().stream().filter(r -> r.get("type").equals("LOW STOCK")).toList());
    PdfReports.export(
        dir.resolve("audit-report.pdf"),
        "Audit trail",
        "Fictional academic demo",
        service.audits());
  }

  @Test
  @Order(3)
  void seededParacetamolIssuesAcrossBatchesInFefoOrder() throws Exception {
    var plan = service.previewIssue(1, 500);
    assertEquals(List.of(new Domain.Allocation(1, 445), new Domain.Allocation(2, 55)), plan);
    try {
      assertEquals(plan, service.issue(1, 500, "Demo verification ward", "DEMO-VERIFY-FEFO"));
      var row =
          service.stock().stream()
              .filter(r -> r.get("code").equals("PARA500"))
              .findFirst()
              .orElseThrow();
      assertEquals(1445, ((Number) row.get("available")).intValue());
    } finally {
      try (var c = factory.open()) {
        c.setAutoCommit(false);
        update(c, "DELETE FROM movement WHERE reference=?", "DEMO-VERIFY-FEFO");
        update(c, "DELETE FROM stock_issue WHERE reference=?", "DEMO-VERIFY-FEFO");
        update(c, "UPDATE batch SET quantity=445 WHERE id=1");
        update(c, "UPDATE batch SET quantity=1500 WHERE id=2");
        c.commit();
      }
    }
  }
}
