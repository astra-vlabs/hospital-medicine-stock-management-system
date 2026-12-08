package org.hospital;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.sqlite.SQLiteConfig;

public final class Database {
  /** Stored in PRAGMA user_version. Raise it and add a migration step when the schema changes. */
  public static final int SCHEMA_VERSION = 1;

  /** Application tables, parents before children. Restore copies them in this order. */
  public static final List<String> TABLES =
      List.of(
          "app_user",
          "medicine",
          "supplier",
          "requisition",
          "batch",
          "receipt",
          "stock_issue",
          "movement",
          "stock_count",
          "audit",
          "supplier_review");

  public interface ConnectionFactory {
    Connection open() throws SQLException;
  }

  public record Settings(
      Path databaseFile, boolean demo, Path backupDirectory, boolean dailyBackup, int keepBackups) {}

  /** Reads config/database.properties (or -Dhospital.config / HOSPITAL_CONFIG). */
  public static Settings settings() throws IOException {
    Path config =
        Path.of(
                System.getProperty(
                    "hospital.config",
                    System.getenv().getOrDefault("HOSPITAL_CONFIG", "config/database.properties")))
            .toAbsolutePath();
    Properties p = new Properties();
    if (Files.exists(config))
      try (var in = Files.newInputStream(config)) {
        p.load(in);
      }
    // Relative paths are resolved from the folder that holds the configuration file.
    Path base = config.getParent();
    int keep;
    try {
      keep = Integer.parseInt(p.getProperty("backup.keep", "14").trim());
    } catch (NumberFormatException e) {
      throw new IOException("backup.keep must be a whole number in " + config);
    }
    if (keep < 1) throw new IOException("backup.keep must be at least 1 in " + config);
    return new Settings(
        base.resolve(p.getProperty("database.file", "../data/HospitalMedicine.db").trim()).normalize(),
        Boolean.parseBoolean(p.getProperty("database.demo", "false").trim()),
        base.resolve(p.getProperty("backup.directory", "../backups").trim()).normalize(),
        !p.getProperty("backup.daily", "true").trim().equalsIgnoreCase("false"),
        keep);
  }

  /**
   * Connection factory for the configured database file. Creates the schema (and the demo data when
   * database.demo=true) the first time, and takes the day's automatic backup.
   */
  public static ConnectionFactory configured() throws IOException, SQLException {
    Settings settings = settings();
    ConnectionFactory factory = sqlite(settings.databaseFile());
    initialize(factory, settings.demo());
    if (settings.dailyBackup()) dailyBackup(factory, settings);
    return factory;
  }

  public static ConnectionFactory sqlite(Path file) {
    Path absolute = file.toAbsolutePath().normalize();
    SQLiteConfig config = new SQLiteConfig();
    config.enforceForeignKeys(true);
    config.setBusyTimeout(15000);
    config.setJournalMode(SQLiteConfig.JournalMode.WAL);
    config.setSynchronous(SQLiteConfig.SynchronousMode.FULL);
    // Writers take the write lock when the transaction begins, so concurrent stock deductions wait
    // for each other (up to the busy timeout) and then re-read current balances.
    config.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
    Properties properties = config.toProperties();
    String url = "jdbc:sqlite:" + absolute;
    return () -> {
      try {
        Files.createDirectories(absolute.getParent());
      } catch (IOException e) {
        throw new SQLException("Cannot create the database folder " + absolute.getParent(), e);
      }
      return DriverManager.getConnection(url, properties);
    };
  }

  /** Creates the schema on a new, empty database file. Existing databases are left unchanged. */
  public static void initialize(ConnectionFactory factory, boolean demo)
      throws SQLException, IOException {
    try (var c = factory.open()) {
      if (version(c) == SCHEMA_VERSION) return;
      c.setAutoCommit(false); // BEGIN IMMEDIATE: one process creates the schema, others wait
      try (var s = c.createStatement()) {
        int version = version(c);
        if (version > SCHEMA_VERSION)
          throw new SQLException("This database was created by a newer version of Hospital Medicine.");
        if (version < SCHEMA_VERSION) {
          if (!query(c, "SELECT name FROM sqlite_master WHERE type='table'").isEmpty())
            throw new SQLException(
                "The database file contains other tables and was left unchanged. Configure a new"
                    + " database.file.");
          for (String sql : statements(resource("/db/schema.sql"))) s.executeUpdate(sql);
          if (demo) for (String sql : statements(resource("/db/demo-seed.sql"))) s.executeUpdate(sql);
          s.executeUpdate("PRAGMA user_version=" + SCHEMA_VERSION);
          RuntimeLog.info("DATABASE_CREATED demo=" + demo);
        }
        c.commit();
      } catch (SQLException | IOException | RuntimeException e) {
        c.rollback();
        throw e;
      }
    }
  }

  /** Writes a consistent copy of the live database to a new file and verifies the copy. */
  public static void backupTo(ConnectionFactory factory, Path target) throws SQLException {
    try (var c = factory.open();
        var s = c.prepareStatement("VACUUM INTO ?")) {
      s.setString(1, target.toAbsolutePath().toString());
      s.execute();
    }
    verifyBackup(target);
  }

  /** Checks that a file is an intact Hospital Medicine database with this schema version. */
  public static void verifyBackup(Path file) throws SQLException {
    if (!Files.isRegularFile(file))
      throw new IllegalArgumentException("Backup file not found: " + file);
    SQLiteConfig config = new SQLiteConfig();
    config.setBusyTimeout(15000);
    try (var c =
            DriverManager.getConnection(
                "jdbc:sqlite:" + file.toAbsolutePath(), config.toProperties());
        var s = c.createStatement()) {
      // A backup must be one self-contained file, not a WAL database with side files.
      s.execute("PRAGMA journal_mode=DELETE");
      var check = query(c, "PRAGMA integrity_check");
      if (check.size() != 1 || !"ok".equals(check.get(0).values().iterator().next()))
        throw new IllegalArgumentException("The backup failed its integrity check: " + file);
      if (version(c) != SCHEMA_VERSION)
        throw new IllegalArgumentException(
            "This file is not a Hospital Medicine backup for this version: " + file);
    } catch (SQLException e) {
      String message = Objects.toString(e.getMessage(), "");
      if (message.contains("SQLITE_NOTADB") || message.contains("not a database"))
        throw new IllegalArgumentException("The selected file is not a Hospital Medicine backup.");
      throw e;
    }
  }

  public static List<Map<String, Object>> listBackups(Path directory) throws IOException {
    if (!Files.isDirectory(directory)) return List.of();
    var rows = new ArrayList<Map<String, Object>>();
    try (var files = Files.list(directory)) {
      for (Path f :
          files
              .filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".db"))
              .toList()) {
        var row = new LinkedHashMap<String, Object>();
        row.put("file", f.getFileName().toString());
        row.put("size_kb", (Files.size(f) + 1023) / 1024);
        row.put(
            "saved",
            LocalDateTime.ofInstant(Files.getLastModifiedTime(f).toInstant(), ZoneId.systemDefault())
                .withNano(0)
                .toString()
                .replace('T', ' '));
        rows.add(row);
      }
    }
    rows.sort(Comparator.comparing((Map<String, Object> r) -> (String) r.get("saved")).reversed());
    return rows;
  }

  /** Saves HospitalMedicine-auto-yyyyMMdd.db once a day and keeps the newest keepBackups copies. */
  static void dailyBackup(ConnectionFactory factory, Settings settings) {
    Path directory = settings.backupDirectory();
    Path target =
        directory.resolve(
            "HospitalMedicine-auto-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + ".db");
    if (Files.exists(target)) return;
    try {
      Files.createDirectories(directory);
      backupTo(factory, target);
      RuntimeLog.info("AUTO_BACKUP " + target);
      try (var files = Files.list(directory)) {
        var automatic =
            files
                .filter(f -> f.getFileName().toString().matches("HospitalMedicine-auto-\\d{8}\\.db"))
                .sorted(Comparator.reverseOrder())
                .toList();
        for (Path old : automatic.subList(Math.min(settings.keepBackups(), automatic.size()), automatic.size()))
          Files.deleteIfExists(old);
      }
    } catch (Exception e) {
      // A failed automatic copy must not block stock work; it is logged and retried next launch.
      RuntimeLog.failure("Automatic daily backup failed: " + target, e);
    }
  }

  public static List<Map<String, Object>> query(Connection c, String sql, Object... args)
      throws SQLException {
    try (var s = c.prepareStatement(sql)) {
      bind(s, args);
      try (var r = s.executeQuery()) {
        var rows = new ArrayList<Map<String, Object>>();
        var meta = r.getMetaData();
        while (r.next()) {
          var row = new LinkedHashMap<String, Object>();
          for (int i = 1; i <= meta.getColumnCount(); i++)
            row.put(meta.getColumnLabel(i), value(r.getObject(i), meta.getColumnTypeName(i)));
          rows.add(row);
        }
        return rows;
      }
    }
  }

  public static int update(Connection c, String sql, Object... args) throws SQLException {
    try (var s = c.prepareStatement(sql)) {
      bind(s, args);
      return s.executeUpdate();
    }
  }

  public static int insert(Connection c, String sql, Object... args) throws SQLException {
    try (var s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      bind(s, args);
      s.executeUpdate();
      try (var r = s.getGeneratedKeys()) {
        r.next();
        return r.getInt(1);
      }
    }
  }

  /** SQLite stores dates as ISO text and flags as 0/1; present them as java.sql.Date and Boolean. */
  private static Object value(Object value, String declaredType) {
    if (value == null || declaredType == null) return value;
    switch (declaredType.toUpperCase(Locale.ROOT)) {
      case "DATE":
        if (value instanceof String text) return java.sql.Date.valueOf(LocalDate.parse(text));
        if (value instanceof java.util.Date date && !(value instanceof java.sql.Date))
          return new java.sql.Date(date.getTime());
        return value;
      case "BOOLEAN":
        return value instanceof Number n ? n.intValue() != 0 : value;
      default:
        return value;
    }
  }

  private static void bind(PreparedStatement s, Object[] args) throws SQLException {
    for (int i = 0; i < args.length; i++) {
      Object value = args[i];
      if (value instanceof LocalDate d) value = d.toString();
      else if (value instanceof java.sql.Date d) value = d.toLocalDate().toString();
      else if (value instanceof Boolean b) value = b ? 1 : 0;
      s.setObject(i + 1, value);
    }
  }

  private static int version(Connection c) throws SQLException {
    try (var s = c.createStatement();
        var r = s.executeQuery("PRAGMA user_version")) {
      return r.next() ? r.getInt(1) : 0;
    }
  }

  private static String resource(String name) throws IOException {
    try (var in = Database.class.getResourceAsStream(name)) {
      if (in == null) throw new IOException("Missing application resource " + name);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  /** Splits a script on semicolons outside quoted strings, dropping -- comments. */
  static List<String> statements(String script) {
    var result = new ArrayList<String>();
    var current = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < script.length(); i++) {
      char ch = script.charAt(i);
      if (!quoted && ch == '-' && i + 1 < script.length() && script.charAt(i + 1) == '-') {
        int end = script.indexOf('\n', i);
        i = end < 0 ? script.length() : end;
        current.append('\n');
        continue;
      }
      if (ch == '\'') quoted = !quoted;
      if (!quoted && ch == ';') {
        if (!current.toString().isBlank()) result.add(current.toString().trim());
        current.setLength(0);
      } else current.append(ch);
    }
    if (!current.toString().isBlank()) result.add(current.toString().trim());
    return result;
  }
}
