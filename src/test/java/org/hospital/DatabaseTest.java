package org.hospital;

import static org.hospital.Database.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class DatabaseTest {
  @TempDir Path folder;

  static int count(Database.ConnectionFactory factory, String sql) throws SQLException {
    try (var c = factory.open()) {
      return ((Number) query(c, sql).get(0).values().iterator().next()).intValue();
    }
  }

  @Test
  void newDatabaseGetsSchemaOnceAndExistingDataIsKept() throws Exception {
    var factory = sqlite(folder.resolve("data/new.db"));
    initialize(factory, false);
    assertEquals(TABLES.size(), count(factory, "SELECT COUNT(*) FROM sqlite_master WHERE type='table'"));
    try (var c = factory.open()) {
      update(c, "INSERT INTO medicine(code,name,unit,reorder_level) VALUES('X','X','ml',1)");
      assertEquals("wal", query(c, "PRAGMA journal_mode").get(0).get("journal_mode"));
    }
    assertEquals(1, count(factory, "PRAGMA foreign_keys"));
    initialize(factory, true); // an existing database never receives demo data
    assertEquals(1, count(factory, "SELECT COUNT(*) FROM medicine"));
  }

  @Test
  void unrelatedDatabaseIsLeftUnchanged() throws Exception {
    var factory = sqlite(folder.resolve("other.db"));
    try (var c = factory.open()) {
      update(c, "CREATE TABLE notes(text TEXT)");
    }
    assertThrows(SQLException.class, () -> initialize(factory, false));
    assertEquals(1, count(factory, "SELECT COUNT(*) FROM sqlite_master WHERE type='table'"));
  }

  @Test
  void firstAdministratorIsCreatedOnlyOnce() throws Exception {
    var factory = sqlite(folder.resolve("setup.db"));
    initialize(factory, false);
    assertTrue(StockService.setupRequired(factory));
    assertThrows(
        IllegalArgumentException.class,
        () -> new StockService(factory).createFirstAdministrator("admin", "short"));
    new StockService(factory).createFirstAdministrator("admin", "FirstAdminPass2026!");
    assertFalse(StockService.setupRequired(factory));
    assertThrows(
        IllegalArgumentException.class,
        () -> new StockService(factory).createFirstAdministrator("second", "SecondAdminPass2026!"));
    var service = new StockService(factory);
    var user = service.login("ADMIN", "FirstAdminPass2026!");
    assertEquals(Domain.Role.SYSTEM_ADMINISTRATOR, user.role());
    assertFalse(user.mustChange());
    assertTrue(service.audits().stream().anyMatch(r -> r.get("action").equals("SETUP")));
  }

  @Test
  void configuredResolvesPathsSeedsDemoAndKeepsNewestDailyBackups() throws Exception {
    Path config = folder.resolve("app/config/database.properties");
    Files.createDirectories(config.getParent());
    Files.writeString(
        config,
        "database.file=../data/hospital.db\ndatabase.demo=true\nbackup.directory=../backups\n"
            + "backup.keep=2\n");
    Path backups = folder.resolve("app/backups");
    Files.createDirectories(backups);
    for (String day : List.of("20200101", "20200102", "20200103"))
      Files.writeString(backups.resolve("HospitalMedicine-auto-" + day + ".db"), "old");
    Files.writeString(backups.resolve("HospitalMedicine-manual.db"), "kept");
    String previous = System.setProperty("hospital.config", config.toString());
    try {
      assertEquals(folder.resolve("app/data/hospital.db"), settings().databaseFile());
      var factory = configured();
      assertEquals(12, count(factory, "SELECT COUNT(*) FROM medicine"));
      Path today =
          backups.resolve(
              "HospitalMedicine-auto-"
                  + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                  + ".db");
      verifyBackup(today);
      assertTrue(Files.exists(backups.resolve("HospitalMedicine-auto-20200103.db")));
      assertFalse(Files.exists(backups.resolve("HospitalMedicine-auto-20200102.db")));
      assertFalse(Files.exists(backups.resolve("HospitalMedicine-auto-20200101.db")));
      assertTrue(Files.exists(backups.resolve("HospitalMedicine-manual.db")));
      configured(); // the same day: no second automatic copy, no second seed
      assertEquals(3, listBackups(backups).size());
      assertEquals(12, count(factory, "SELECT COUNT(*) FROM medicine"));
    } finally {
      if (previous == null) System.clearProperty("hospital.config");
      else System.setProperty("hospital.config", previous);
    }
  }

  @Test
  void scriptSplitterKeepsSemicolonsInsideText() {
    assertEquals(
        List.of("INSERT INTO t VALUES('a;b')", "SELECT 'it''s'"),
        statements("-- comment; here\nINSERT INTO t VALUES('a;b');\nSELECT 'it''s';\n"));
  }
}
