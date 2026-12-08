package org.hospital;

import static org.hospital.Database.*;
import static org.hospital.Domain.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class ServiceTest {
  @TempDir Path folder;
  Database.ConnectionFactory factory;
  StockService service;
  LocalDate today = LocalDate.now();

  @BeforeEach
  void setup() throws Exception {
    factory = Database.sqlite(folder.resolve("test.db"));
    Database.initialize(factory, false);
    try (var c = factory.open()) {
      String hash = Passwords.hash("DemoHospital2026!");
      for (var role : Role.values())
        update(
            c,
            "INSERT INTO app_user(username,password_hash,role,must_change) VALUES(?,?,?,0)",
            role.name(),
            hash,
            role.name());
    }
    service = new StockService(factory);
    service.login("SYSTEM_ADMINISTRATOR", "DemoHospital2026!");
    service.saveMedicine(null, "PARA", "Paracetamol", "tablets", 40, true);
    service.saveSupplier(null, "MedSupply", "Contact", "0123", "med@example.org", true);
  }

  void role(Role role) throws Exception {
    service.login(role.name(), "DemoHospital2026!");
  }

  void receive(String batch, int q, int days) throws Exception {
    service.receive(1, 1, batch, today.plusDays(days), q, today, "NOTE-" + batch, null);
  }

  int available() throws Exception {
    return ((Number) service.stock().get(0).get("available")).intValue();
  }

  @Test
  void orderedRequisitionAcceptsDeliveryAndReviewsAppearInSupplierReport() throws Exception {
    int req = service.raiseRequisition(1, 1, 100, today.plusDays(5));
    role(Role.ADMINISTRATOR);
    service.requisitionStatus(req, true);
    service.orderRequisition(req);
    assertEquals("ORDERED", service.requisitions().get(0).get("status"));
    assertThrows(IllegalArgumentException.class, () -> service.orderRequisition(req));
    role(Role.STOREKEEPER);
    service.receive(1, 1, "ORDERED-BATCH", today.plusDays(90), 100, today, "ORDERED-NOTE", req);
    assertEquals("FULFILLED", service.requisitions().get(0).get("status"));
    try (var c = factory.open()) {
      update(
          c,
          "INSERT INTO"
              + " supplier_review(supplier_id,review_date,order_accuracy_percent,price_variance_percent,notes)"
              + " VALUES(?,?,?,?,?)",
          1,
          today,
          95.0,
          2.5,
          "Test review");
    }
    role(Role.ADMINISTRATOR);
    var report = service.report("Supplier", today, today).get(0);
    assertEquals(95.0, ((Number) report.get("order_accuracy_percent")).doubleValue(), 0.001);
    assertEquals(2.5, ((Number) report.get("price_variance_percent")).doubleValue(), 0.001);
  }

  @Test
  void receiptIssueAndAudit() throws Exception {
    receive("LATE", 50, 60);
    receive("EARLY", 30, 20);
    role(Role.PHARMACIST);
    assertEquals(80, available());
    assertEquals(
        List.of(new Allocation(2, 30), new Allocation(1, 20)),
        service.issue(1, 50, "Ward A", "REQ-1"));
    assertEquals(30, available());
    assertEquals(4, service.movements().size());
    assertTrue(service.alerts().stream().anyMatch(a -> a.get("type").equals("LOW STOCK")));
  }

  @Test
  void issueOverStockLeavesBalancesIntact() throws Exception {
    receive("A", 80, 60);
    role(Role.PHARMACIST);
    assertThrows(IllegalArgumentException.class, () -> service.issue(1, 100, "Ward", "REF"));
    assertEquals(80, available());
    assertEquals(1, service.movements().size());
  }

  @Test
  void duplicateReceiptRollsBackBatchIncrement() throws Exception {
    receive("A", 80, 60);
    assertThrows(SQLException.class, () -> receive("A", 80, 60));
    assertEquals(80, available());
  }

  @Test
  void deliveryMatchesAndCompletesRequisition() throws Exception {
    int r = service.raiseRequisition(1, 1, 100, today.plusDays(3));
    service.requisitionStatus(r, true);
    service.receive(1, 1, "A", today.plusDays(50), 40, today, "N1", null);
    assertEquals("PARTIAL", service.requisitions().get(0).get("status"));
    service.receive(1, 1, "B", today.plusDays(60), 60, today, "N2", r);
    assertEquals("FULFILLED", service.requisitions().get(0).get("status"));
    var supplier = service.report("Supplier", today, today).get(0);
    assertEquals(2, ((Number) supplier.get("on_time")).intValue());
    assertEquals(100, ((Number) supplier.get("received")).intValue());
  }

  @Test
  void overDeliveryIsAtomic() throws Exception {
    int r = service.raiseRequisition(1, 1, 10, today);
    service.requisitionStatus(r, true);
    assertThrows(
        IllegalArgumentException.class,
        () -> service.receive(1, 1, "A", today.plusDays(50), 11, today, "N", r));
    assertEquals(0, available());
    assertEquals(0, ((Number) service.requisitions().get(0).get("delivered")).intValue());
  }

  @Test
  void pendingRequisitionCannotReceive() throws Exception {
    int r = service.raiseRequisition(1, 1, 10, today);
    assertThrows(
        IllegalArgumentException.class,
        () -> service.receive(1, 1, "A", today.plusDays(50), 10, today, "N", r));
  }

  @Test
  void lockoutResetAndForcedChange() throws Exception {
    for (int i = 0; i < 3; i++)
      assertThrows(
          IllegalArgumentException.class, () -> service.login("PHARMACIST", "WrongPassword2026!"));
    assertThrows(IllegalArgumentException.class, () -> role(Role.PHARMACIST));
    role(Role.SYSTEM_ADMINISTRATOR);
    service.resetPassword(2, "TemporaryPass2026!");
    assertTrue(service.login("PHARMACIST", "TemporaryPass2026!").mustChange());
    assertThrows(SecurityException.class, service::stock);
    service.changePassword("TemporaryPass2026!", "ReplacementPass2026!");
    assertDoesNotThrow(service::stock);
    assertThrows(
        IllegalArgumentException.class, () -> service.login("PHARMACIST", "TemporaryPass2026!"));
  }

  @Test
  void permissionsEnforcedInService() throws Exception {
    role(Role.STOREKEEPER);
    assertThrows(SecurityException.class, () -> service.issue(1, 1, "Ward", "Ref"));
    assertThrows(SecurityException.class, service::users);
    assertThrows(SecurityException.class, () -> service.backup("D:\\test.bak"));
    role(Role.ADMINISTRATOR);
    assertThrows(
        SecurityException.class,
        () ->
            service.saveUser(
                null, "escalated", Role.SYSTEM_ADMINISTRATOR, true, "DemoHospital2026!"));
  }

  @Test
  void disabledAccountRevokesSession() throws Exception {
    try (var c = factory.open()) {
      update(c, "UPDATE app_user SET active=0 WHERE username='SYSTEM_ADMINISTRATOR'");
    }
    assertThrows(SecurityException.class, service::stock);
  }

  @Test
  void countProducesVarianceAndReportBalances() throws Exception {
    receive("A", 80, 50);
    service.count(1, 75, "Physical count");
    role(Role.PHARMACIST);
    service.issue(1, 50, "ICU", "R1");
    role(Role.ADMINISTRATOR);
    var stock = service.report("Stock", today, today).get(0);
    assertEquals(0, ((Number) stock.get("opening")).intValue());
    assertEquals(80, ((Number) stock.get("received")).intValue());
    assertEquals(50, ((Number) stock.get("issued")).intValue());
    assertEquals(-5, ((Number) stock.get("adjustments")).intValue());
    assertEquals(25, ((Number) stock.get("closing")).intValue());
    assertEquals(
        -5, ((Number) service.report("Variance", today, today).get(0).get("variance")).intValue());
  }

  @Test
  void expiryAlertsAndExpiredStockUnavailable() throws Exception {
    receive("A", 40, 30);
    receive("B", 50, 31);
    assertEquals(
        1, service.alerts().stream().filter(r -> r.get("type").equals("EXPIRING")).count());
    try (var c = factory.open()) {
      update(c, "UPDATE batch SET expiry_date=? WHERE id=1", today.minusDays(1));
    }
    assertEquals(50, available());
    assertTrue(service.alerts().stream().anyMatch(r -> r.get("type").equals("EXPIRED / HOLD")));
    role(Role.PHARMACIST);
    assertEquals(List.of(new Allocation(2, 50)), service.issue(1, 50, "ICU", "X"));
    assertThrows(IllegalArgumentException.class, () -> service.issue(1, 1, "ICU", "Y"));
  }

  @Test
  void validationRejectsInvalidDataAndDateRange() throws Exception {
    assertThrows(
        IllegalArgumentException.class,
        () -> service.receive(1, 1, "A", today.minusDays(1), 1, today, "X", null));
    assertThrows(IllegalArgumentException.class, () -> service.raiseRequisition(1, 1, 0, today));
    assertThrows(
        IllegalArgumentException.class, () -> service.saveMedicine(null, "X", " ", "ml", 1, true));
    assertThrows(
        IllegalArgumentException.class, () -> service.report("Stock", today, today.minusDays(1)));
  }

  @Test
  void noIssueAfterMedicineDeactivated() throws Exception {
    receive("A", 10, 60);
    service.saveMedicine(1, "PARA", "Paracetamol", "tablets", 40, false);
    role(Role.PHARMACIST);
    assertThrows(IllegalArgumentException.class, () -> service.issue(1, 1, "Ward", "R"));
  }

  @Test
  void injectionInputsAreData() throws Exception {
    service.saveMedicine(null, "X'--", "Drug'; DROP TABLE batch;--", "ml", 1, true);
    assertEquals(2, service.stock().size());
    assertDoesNotThrow(service::batches);
  }

  @Test
  void consumptionDateAndWardReport() throws Exception {
    receive("A", 80, 50);
    role(Role.PHARMACIST);
    service.issue(1, 15, "ICU", "ICU-1");
    service.issue(1, 10, "Ward B", "WB-1");
    var rows = service.report("Consumption", today, today);
    assertEquals(2, rows.size());
    assertEquals(25, rows.stream().mapToInt(r -> ((Number) r.get("issued")).intValue()).sum());
    assertTrue(service.report("Consumption", today.minusDays(10), today.minusDays(1)).isEmpty());
  }

  @Test
  void duplicateIssueReferenceCannotDeductTwice() throws Exception {
    receive("A", 80, 50);
    role(Role.PHARMACIST);
    service.issue(1, 20, "ICU", "UNIQUE-ISSUE");
    assertThrows(SQLException.class, () -> service.issue(1, 20, "ICU", "UNIQUE-ISSUE"));
    assertEquals(60, available());
    assertEquals(2, service.movements().size());
  }

  @Test
  void userAdministrationAndCatalogueEdits() throws Exception {
    service.saveUser(null, "newUser", Role.STOREKEEPER, true, "TemporaryPass2026!");
    int userId =
        ((Number)
                service.users().stream()
                    .filter(r -> r.get("username").equals("newUser"))
                    .findFirst()
                    .orElseThrow()
                    .get("id"))
            .intValue();
    StockService staff = new StockService(factory);
    assertTrue(staff.login("newUser", "TemporaryPass2026!").mustChange());
    staff.changePassword("TemporaryPass2026!", "ReplacementPass2026!");
    assertDoesNotThrow(staff::stock);
    service.saveUser(userId, "renamedUser", Role.PHARMACIST, true, "");
    assertThrows(SecurityException.class, staff::stock);
    assertEquals(Role.PHARMACIST, staff.login("renamedUser", "ReplacementPass2026!").role());
    service.saveUser(userId, "renamedUser", Role.PHARMACIST, false, "");
    assertThrows(SecurityException.class, staff::stock);
    assertThrows(
        IllegalArgumentException.class,
        () -> service.saveUser(4, "SYSTEM_ADMINISTRATOR", Role.SYSTEM_ADMINISTRATOR, false, ""));
    service.saveSupplier(1, "Updated supplier", "New contact", "0999", "new@example.org", true);
    assertEquals("Updated supplier", service.suppliers().get(0).get("name"));
    service.saveMedicine(1, "PARA", "Updated medicine", "tablets", 25, true);
    assertEquals("Updated medicine", service.stock().get(0).get("name"));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.saveSupplier(null, "Bad", "Contact", "123", "bad-email", true));
    assertThrows(IllegalArgumentException.class, () -> service.backup("invalid-path"));
  }

  @Test
  void verifiedBackupAndRestoreReplaceAllData() throws Exception {
    receive("A", 80, 60);
    Path backup = folder.resolve("backups/first.db");
    assertEquals(backup, service.backup(backup.toString()));
    assertDoesNotThrow(() -> Database.verifyBackup(backup));
    assertThrows(IllegalArgumentException.class, () -> service.backup(backup.toString()));
    assertThrows(
        IllegalArgumentException.class, () -> service.backup(folder.resolve("x.bak").toString()));
    role(Role.PHARMACIST);
    service.issue(1, 30, "ICU", "AFTER-BACKUP");
    role(Role.STOREKEEPER);
    assertThrows(
        SecurityException.class, () -> service.restore(backup, folder.resolve("backups/no.db")));
    role(Role.SYSTEM_ADMINISTRATOR);
    Path notBackup = Files.writeString(folder.resolve("notes.db"), "not a database");
    assertThrows(
        IllegalArgumentException.class,
        () -> service.restore(notBackup, folder.resolve("backups/unused.db")));
    Path safety = folder.resolve("backups/before-restore.db");
    service.restore(backup, safety);
    assertThrows(SecurityException.class, service::stock, "Restore signs everyone out");
    role(Role.SYSTEM_ADMINISTRATOR);
    assertEquals(80, available());
    assertEquals(1, service.movements().size());
    var actions = service.audits().stream().map(r -> r.get("action")).toList();
    assertTrue(actions.contains("BACKUP"), "The backup records that it was taken");
    assertTrue(actions.contains("RESTORE"));
    var previous = new StockService(Database.sqlite(safety));
    previous.login("SYSTEM_ADMINISTRATOR", "DemoHospital2026!");
    assertEquals(50, ((Number) previous.stock().get(0).get("available")).intValue());
  }

  @Test
  void usernamesAndCodesAreCaseInsensitive() throws Exception {
    assertEquals(Role.PHARMACIST, service.login("pharmacist", "DemoHospital2026!").role());
    role(Role.SYSTEM_ADMINISTRATOR);
    assertThrows(
        SQLException.class, () -> service.saveMedicine(null, "para", "Other", "ml", 1, true));
  }

  @Test
  void ambiguousMatchingRequiresSelection() throws Exception {
    int a = service.raiseRequisition(1, 1, 50, today),
        b = service.raiseRequisition(1, 1, 50, today);
    service.requisitionStatus(a, true);
    service.requisitionStatus(b, true);
    assertThrows(IllegalArgumentException.class, () -> receive("A", 20, 60));
    assertEquals(0, available());
    service.receive(1, 1, "A", today.plusDays(60), 20, today, "N1", a);
    assertEquals(20, available());
  }

  @Test
  void concurrentIssuesNeverOversell() throws Exception {
    receive("A", 80, 50);
    StockService second = new StockService(factory);
    second.login("PHARMACIST", "DemoHospital2026!");
    role(Role.PHARMACIST);
    var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
    var latch = new java.util.concurrent.CountDownLatch(1);
    try {
      var first =
          executor.submit(
              () -> {
                latch.await();
                try {
                  service.issue(1, 50, "ICU", "C1");
                  return true;
                } catch (SQLException | IllegalArgumentException e) {
                  return false;
                }
              });
      var other =
          executor.submit(
              () -> {
                latch.await();
                try {
                  second.issue(1, 50, "Ward", "C2");
                  return true;
                } catch (SQLException | IllegalArgumentException e) {
                  return false;
                }
              });
      latch.countDown();
      assertNotEquals(
          first.get(15, java.util.concurrent.TimeUnit.SECONDS),
          other.get(15, java.util.concurrent.TimeUnit.SECONDS));
      assertEquals(30, available());
      assertEquals(2, service.movements().size());
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void pdfReportIsReadable() throws Exception {
    receive("A", 80, 50);
    Path out = Path.of("target/sample-stock-report.pdf");
    PdfReports.export(out, "Stock report", today.toString(), service.report("Stock", today, today));
    try (var doc = org.apache.pdfbox.pdmodel.PDDocument.load(out.toFile())) {
      assertTrue(doc.getNumberOfPages() > 0);
      String text = new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
      assertTrue(text.contains("Paracetamol"));
      assertTrue(text.contains("closing: 80"));
      javax.imageio.ImageIO.write(
          new org.apache.pdfbox.rendering.PDFRenderer(doc).renderImageWithDPI(0, 100),
          "png",
          Path.of("target/sample-stock-report.png").toFile());
    }
  }

  @Test
  void pdfPaginatesLongUnicodeRecords() throws Exception {
    var rows = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < 20; i++)
      rows.add(Map.of("medicine", "Médicament " + i, "detail", "W".repeat(200)));
    Path out = Files.createTempFile("hospital-long-report", ".pdf");
    try {
      PdfReports.export(out, "Supplier report", today.toString(), rows);
      try (var doc = org.apache.pdfbox.pdmodel.PDDocument.load(out.toFile())) {
        assertTrue(doc.getNumberOfPages() > 1);
        assertTrue(
            new org.apache.pdfbox.text.PDFTextStripper().getText(doc).contains("Médicament"));
        new org.apache.pdfbox.text.PDFTextStripper() {
          protected void processTextPosition(org.apache.pdfbox.text.TextPosition position) {
            assertTrue(position.getXDirAdj() + position.getWidthDirAdj() < 560);
            super.processTextPosition(position);
          }
        }.getText(doc);
      }
    } finally {
      Files.deleteIfExists(out);
    }
  }
}
