package org.hospital;

import static org.hospital.Database.*;
import static org.hospital.Domain.*;

import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;

public final class StockService {
  private final Database.ConnectionFactory factory;
  private final Clock clock;
  private User session;

  public StockService(Database.ConnectionFactory factory) {
    this(factory, Clock.systemDefaultZone());
  }

  public StockService(Database.ConnectionFactory factory, Clock clock) {
    this.factory = factory;
    this.clock = clock;
  }

  public User user() {
    return session;
  }

  private LocalDate today() {
    return LocalDate.now(clock);
  }

  private interface Work<T> {
    T run(Connection c) throws SQLException;
  }

  private <T> T transaction(Work<T> work) throws SQLException {
    try (var c = factory.open()) {
      c.setAutoCommit(false);
      c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
      try {
        T result = work.run(c);
        c.commit();
        return result;
      } catch (SQLException | RuntimeException e) {
        c.rollback();
        throw e;
      }
    }
  }

  private List<Map<String, Object>> read(String sql, Object... args) throws SQLException {
    try (var c = factory.open()) {
      return query(c, sql, args);
    }
  }

  private static int n(Map<String, Object> r, String key) {
    return ((Number) r.get(key)).intValue();
  }

  private static boolean flag(Object o) {
    return o instanceof Boolean b ? b : ((Number) o).intValue() != 0;
  }

  private void authorize(Permission permission) throws SQLException {
    if (session == null) throw new SecurityException("Please sign in.");
    var rows = read("SELECT * FROM app_user WHERE id=?", session.id());
    if (rows.isEmpty()
        || !flag(rows.get(0).get("active"))
        || n(rows.get(0), "failed_attempts") >= 3
        || !rows.get(0).get("role").equals(session.role().name())) {
      session = null;
      throw new SecurityException("Your account changed. Please sign in again.");
    }
    if (flag(rows.get(0).get("must_change")))
      throw new SecurityException("Change your temporary password first.");
    if (!allowed(session.role(), permission))
      throw new SecurityException("Your role cannot perform this action.");
  }

  private void audit(Connection c, String action, String detail) throws SQLException {
    update(
        c,
        "INSERT INTO audit(user_id,action,detail) VALUES(?,?,?)",
        session == null ? null : session.id(),
        action,
        detail);
  }

  public User login(String username, String password) throws SQLException {
    session = null;
    required(username, "Username", 60);
    User candidate =
        transaction(
            c -> {
              var rows = query(c, "SELECT * FROM app_user WHERE username=?", username.trim());
              if (rows.isEmpty()) {
                Passwords.verify(
                    password,
                    "pbkdf2$210000$AAAAAAAAAAAAAAAAAAAAAA==$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
                return null;
              }
              var r = rows.get(0);
              if (!flag(r.get("active")) || n(r, "failed_attempts") >= 3) return null;
              if (!Passwords.verify(password, (String) r.get("password_hash"))) {
                update(
                    c,
                    "UPDATE app_user SET failed_attempts=failed_attempts+1 WHERE id=?",
                    r.get("id"));
                update(
                    c,
                    "INSERT INTO audit(user_id,action,detail) VALUES(?,'LOGIN_FAILED','Invalid"
                        + " credentials')",
                    r.get("id"));
                return null;
              }
              update(c, "UPDATE app_user SET failed_attempts=0 WHERE id=?", r.get("id"));
              update(
                  c,
                  "INSERT INTO audit(user_id,action,detail) VALUES(?,'LOGIN','Successful sign in')",
                  r.get("id"));
              return new User(
                  n(r, "id"),
                  (String) r.get("username"),
                  Role.valueOf((String) r.get("role")),
                  flag(r.get("must_change")));
            });
    if (candidate == null)
      throw new IllegalArgumentException(
          "Login unsuccessful. Check your credentials. After three failures ask an administrator to"
              + " reset your account.");
    session = candidate;
    return candidate;
  }

  public void logout() {
    session = null;
  }

  /** True while the database has no accounts and the first System Administrator must be created. */
  public static boolean setupRequired(Database.ConnectionFactory factory) throws SQLException {
    try (var c = factory.open()) {
      return n(query(c, "SELECT COUNT(*) AS n FROM app_user").get(0), "n") == 0;
    }
  }

  public void createFirstAdministrator(String username, String password) throws SQLException {
    required(username, "Username", 60);
    String hash = Passwords.hash(password);
    transaction(
        c -> {
          if (n(query(c, "SELECT COUNT(*) AS n FROM app_user").get(0), "n") > 0)
            throw new IllegalArgumentException(
                "Setup is already complete. Sign in with an existing account.");
          int id =
              insert(
                  c,
                  "INSERT INTO app_user(username,password_hash,role,active,must_change)"
                      + " VALUES(?,?,'SYSTEM_ADMINISTRATOR',1,0)",
                  username.trim(),
                  hash);
          update(
              c,
              "INSERT INTO audit(user_id,action,detail) VALUES(?,'SETUP','First system"
                  + " administrator created')",
              id);
          return null;
        });
  }

  public void changePassword(String current, String replacement) throws SQLException {
    if (session == null) throw new SecurityException("Please sign in.");
    String hash = Passwords.hash(replacement);
    transaction(
        c -> {
          var rows = query(c, "SELECT * FROM app_user WHERE id=?", session.id());
          var r = rows.get(0);
          if (!flag(r.get("active"))
              || n(r, "failed_attempts") >= 3
              || !Passwords.verify(current, (String) r.get("password_hash")))
            throw new IllegalArgumentException(
                "Current password is incorrect or account is locked.");
          if (Passwords.verify(replacement, (String) r.get("password_hash")))
            throw new IllegalArgumentException("Choose a different password.");
          update(
              c,
              "UPDATE app_user SET password_hash=?,must_change=0 WHERE id=?",
              hash,
              session.id());
          audit(c, "PASSWORD_CHANGE", "Password changed");
          return null;
        });
    session = new User(session.id(), session.username(), session.role(), false);
  }

  public List<Map<String, Object>> stock() throws SQLException {
    authorize(Permission.VIEW);
    return read(
        "SELECT m.id,m.code,m.name,m.unit,m.reorder_level,m.active,COALESCE(SUM(CAST(b.quantity AS"
            + " bigint)),0) AS on_hand,COALESCE(SUM(CASE WHEN b.expiry_date>? THEN CAST(b.quantity"
            + " AS bigint) ELSE 0 END),0) AS available FROM medicine m LEFT JOIN batch b ON"
            + " b.medicine_id=m.id GROUP BY m.id,m.code,m.name,m.unit,m.reorder_level,m.active"
            + " ORDER BY m.name",
        today());
  }

  public List<Map<String, Object>> batches() throws SQLException {
    authorize(Permission.VIEW);
    return read(
        "SELECT b.id,m.name,b.batch_number,b.expiry_date,b.quantity,s.name AS supplier FROM batch b"
            + " JOIN medicine m ON m.id=b.medicine_id JOIN supplier s ON s.id=b.supplier_id ORDER"
            + " BY b.expiry_date,b.id");
  }

  public List<Map<String, Object>> suppliers() throws SQLException {
    authorize(Permission.VIEW);
    return read("SELECT * FROM supplier ORDER BY name");
  }

  public List<Map<String, Object>> requisitions() throws SQLException {
    authorize(Permission.VIEW);
    return read(
        "SELECT r.id,m.name AS medicine,s.name AS"
            + " supplier,r.quantity,r.delivered,r.due_date,r.status,r.created_at FROM requisition r"
            + " JOIN medicine m ON m.id=r.medicine_id JOIN supplier s ON s.id=r.supplier_id ORDER"
            + " BY r.id DESC");
  }

  public List<Map<String, Object>> users() throws SQLException {
    authorize(Permission.USERS);
    return read(
        "SELECT id,username,role,active,failed_attempts,must_change FROM app_user ORDER BY"
            + " username");
  }

  public List<Map<String, Object>> movements() throws SQLException {
    authorize(Permission.VIEW);
    return read(
        "SELECT"
            + " v.id,m.name,b.batch_number,v.type,v.quantity,v.ward,v.reference,u.username,v.event_date,v.created_at"
            + " FROM movement v JOIN batch b ON b.id=v.batch_id JOIN medicine m ON"
            + " m.id=b.medicine_id JOIN app_user u ON u.id=v.user_id ORDER BY v.id DESC");
  }

  public List<Map<String, Object>> audits() throws SQLException {
    authorize(Permission.USERS);
    return read(
        "SELECT a.id,u.username,a.action,a.detail,a.created_at FROM audit a LEFT JOIN app_user u ON"
            + " u.id=a.user_id ORDER BY a.id DESC");
  }

  public List<Map<String, Object>> alerts() throws SQLException {
    authorize(Permission.VIEW);
    var result = new ArrayList<Map<String, Object>>();
    for (var r : stock())
      if (flag(r.get("active"))
          && low(((Number) r.get("available")).longValue(), n(r, "reorder_level")))
        result.add(
            alert(
                "LOW STOCK",
                r.get("name"),
                "Available: " + r.get("available") + "; reorder: " + r.get("reorder_level")));
    for (var r : batches()) {
      LocalDate expiry = ((java.sql.Date) r.get("expiry_date")).toLocalDate();
      if (n(r, "quantity") > 0 && !expiry.isAfter(today().plusDays(30)))
        result.add(
            alert(
                expiry.isAfter(today()) ? "EXPIRING" : "EXPIRED / HOLD",
                r.get("name"),
                r.get("batch_number") + " • " + expiry + " • " + r.get("quantity") + " units"));
    }
    return result;
  }

  private static Map<String, Object> alert(String type, Object medicine, String detail) {
    var row = new LinkedHashMap<String, Object>();
    row.put("type", type);
    row.put("medicine", medicine);
    row.put("detail", detail);
    return row;
  }

  public void saveMedicine(
      Integer id, String code, String name, String unit, int reorder, boolean active)
      throws SQLException {
    authorize(Permission.CATALOG);
    required(code, "Code", 40);
    required(name, "Medicine name", 100);
    required(unit, "Unit", 20);
    nonnegative(reorder);
    transaction(
        c -> {
          if (id == null)
            insert(
                c,
                "INSERT INTO medicine(code,name,unit,reorder_level,active) VALUES(?,?,?,?,?)",
                code.trim(),
                name.trim(),
                unit.trim(),
                reorder,
                active);
          else
            update(
                c,
                "UPDATE medicine SET code=?,name=?,unit=?,reorder_level=?,active=? WHERE id=?",
                code.trim(),
                name.trim(),
                unit.trim(),
                reorder,
                active,
                id);
          audit(c, "MEDICINE_SAVE", code);
          return null;
        });
  }

  public void saveSupplier(
      Integer id, String name, String contact, String phone, String email, boolean active)
      throws SQLException {
    authorize(Permission.CATALOG);
    required(name, "Supplier", 100);
    required(contact, "Contact", 150);
    required(phone, "Phone", 40);
    required(email, "Email", 150);
    if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
      throw new IllegalArgumentException("Enter a valid supplier email.");
    transaction(
        c -> {
          if (id == null)
            insert(
                c,
                "INSERT INTO supplier(name,contact,phone,email,active) VALUES(?,?,?,?,?)",
                name.trim(),
                contact.trim(),
                phone.trim(),
                email.trim(),
                active);
          else
            update(
                c,
                "UPDATE supplier SET name=?,contact=?,phone=?,email=?,active=? WHERE id=?",
                name.trim(),
                contact.trim(),
                phone.trim(),
                email.trim(),
                active,
                id);
          audit(c, "SUPPLIER_SAVE", name);
          return null;
        });
  }

  private void active(Connection c, String table, int id) throws SQLException {
    if (query(c, "SELECT id FROM " + table + " WHERE id=? AND active=1", id).isEmpty())
      throw new IllegalArgumentException("Select an active " + table + ".");
  }

  public int raiseRequisition(int medicine, int supplier, int quantity, LocalDate due)
      throws SQLException {
    authorize(Permission.REQUISITION);
    positive(quantity);
    if (due == null || due.isBefore(today()))
      throw new IllegalArgumentException("Due date must be today or later.");
    return transaction(
        c -> {
          active(c, "medicine", medicine);
          active(c, "supplier", supplier);
          int id =
              insert(
                  c,
                  "INSERT INTO requisition(medicine_id,supplier_id,quantity,due_date,created_by)"
                      + " VALUES(?,?,?,?,?)",
                  medicine,
                  supplier,
                  quantity,
                  due,
                  session.id());
          audit(c, "REQUISITION_CREATE", "Requisition " + id);
          return id;
        });
  }

  public void requisitionStatus(int id, boolean approve) throws SQLException {
    authorize(Permission.APPROVE);
    transaction(
        c -> {
          var r = query(c, "SELECT * FROM requisition WHERE id=?", id);
          if (r.isEmpty()) throw new IllegalArgumentException("Requisition not found.");
          String status = (String) r.get(0).get("status");
          if (approve && !status.equals("PENDING")
              || !approve && !Set.of("PENDING", "APPROVED", "ORDERED").contains(status))
            throw new IllegalArgumentException(
                "This requisition cannot be changed in its current state.");
          update(
              c,
              "UPDATE requisition SET status=?,approved_by=? WHERE id=?",
              approve ? "APPROVED" : "CANCELLED",
              session.id(),
              id);
          audit(c, "REQUISITION_STATUS", id + " " + (approve ? "APPROVED" : "CANCELLED"));
          return null;
        });
  }

  public void orderRequisition(int id) throws SQLException {
    authorize(Permission.APPROVE);
    transaction(
        c -> {
          if (update(
                  c, "UPDATE requisition SET status='ORDERED' WHERE id=? AND status='APPROVED'", id)
              != 1)
            throw new IllegalArgumentException(
                "Only an approved requisition can be marked ordered.");
          audit(c, "REQUISITION_STATUS", id + " ORDERED");
          return null;
        });
  }

  public void receive(
      int medicine,
      int supplier,
      String number,
      LocalDate expiry,
      int quantity,
      LocalDate date,
      String note,
      Integer requisition)
      throws SQLException {
    authorize(Permission.RECEIVE);
    positive(quantity);
    required(number, "Batch number", 30);
    required(note, "Delivery note", 80);
    receiptDates(date, expiry, today());
    transaction(
        c -> {
          active(c, "medicine", medicine);
          active(c, "supplier", supplier);
          Integer req = requisition;
          if (req == null) {
            var matches =
                query(
                    c,
                    "SELECT id FROM requisition WHERE medicine_id=? AND supplier_id=? AND status IN"
                        + " ('APPROVED','ORDERED','PARTIAL') ORDER BY due_date,id",
                    medicine,
                    supplier);
            if (matches.size() == 1) req = n(matches.get(0), "id");
            else if (matches.size() > 1)
              throw new IllegalArgumentException(
                  "Several requisitions match. Select the delivery's requisition explicitly.");
          }
          if (req != null) {
            var rows = query(c, "SELECT * FROM requisition WHERE id=?", req);
            if (rows.isEmpty()) throw new IllegalArgumentException("Requisition not found.");
            var r = rows.get(0);
            if (n(r, "medicine_id") != medicine
                || n(r, "supplier_id") != supplier
                || !Set.of("APPROVED", "ORDERED", "PARTIAL").contains(r.get("status")))
              throw new IllegalArgumentException(
                  "Delivery does not match an approved requisition.");
            int delivered = Math.addExact(n(r, "delivered"), quantity);
            if (delivered > n(r, "quantity"))
              throw new IllegalArgumentException(
                  "Delivery exceeds the requisition's outstanding quantity.");
            update(
                c,
                "UPDATE requisition SET delivered=?,status=? WHERE id=?",
                delivered,
                delivered == n(r, "quantity") ? "FULFILLED" : "PARTIAL",
                req);
          }
          var rows =
              query(
                  c,
                  "SELECT * FROM batch WHERE medicine_id=? AND batch_number=?",
                  medicine,
                  number.trim());
          int batch;
          if (rows.isEmpty())
            batch =
                insert(
                    c,
                    "INSERT INTO batch(medicine_id,supplier_id,batch_number,expiry_date,quantity)"
                        + " VALUES(?,?,?,?,?)",
                    medicine,
                    supplier,
                    number.trim(),
                    expiry,
                    quantity);
          else {
            var r = rows.get(0);
            if (n(r, "supplier_id") != supplier
                || !r.get("expiry_date").equals(java.sql.Date.valueOf(expiry)))
              throw new IllegalArgumentException(
                  "This batch already has a different supplier or expiry date.");
            batch = n(r, "id");
            int next = Math.addExact(n(r, "quantity"), quantity);
            update(c, "UPDATE batch SET quantity=? WHERE id=?", next, batch);
          }
          insert(
              c,
              "INSERT INTO"
                  + " receipt(batch_id,supplier_id,requisition_id,quantity,delivery_note,received_date,user_id)"
                  + " VALUES(?,?,?,?,?,?,?)",
              batch,
              supplier,
              req,
              quantity,
              note.trim(),
              date,
              session.id());
          movement(c, batch, "RECEIPT", quantity, null, note.trim(), date);
          audit(c, "STOCK_RECEIPT", "Batch " + batch + " quantity " + quantity);
          return null;
        });
  }

  private void movement(
      Connection c, int batch, String type, int quantity, String ward, String ref, LocalDate date)
      throws SQLException {
    insert(
        c,
        "INSERT INTO movement(batch_id,type,quantity,ward,reference,user_id,event_date)"
            + " VALUES(?,?,?,?,?,?,?)",
        batch,
        type,
        quantity,
        ward,
        ref,
        session.id(),
        date);
  }

  public List<Allocation> previewIssue(int medicine, int quantity) throws SQLException {
    authorize(Permission.ISSUE);
    try (var c = factory.open()) {
      return allocations(c, medicine, quantity);
    }
  }

  private List<Allocation> allocations(Connection c, int medicine, int quantity)
      throws SQLException {
    var rows =
        query(
            c,
            "SELECT id,expiry_date,quantity FROM batch WHERE medicine_id=? ORDER BY expiry_date,id",
            medicine);
    var bs = new ArrayList<Batch>();
    for (var r : rows)
      bs.add(
          new Batch(
              n(r, "id"), ((java.sql.Date) r.get("expiry_date")).toLocalDate(), n(r, "quantity")));
    return fefo(bs, quantity, today());
  }

  public List<Allocation> issue(int medicine, int quantity, String ward, String ref)
      throws SQLException {
    authorize(Permission.ISSUE);
    positive(quantity);
    required(ward, "Requesting ward", 100);
    required(ref, "Issue reference", 200);
    return transaction(
        c -> {
          active(c, "medicine", medicine);
          var plan = allocations(c, medicine, quantity);
          insert(
              c,
              "INSERT INTO stock_issue(reference,medicine_id,quantity,ward,user_id)"
                  + " VALUES(?,?,?,?,?)",
              ref.trim(),
              medicine,
              quantity,
              ward.trim(),
              session.id());
          for (var a : plan) {
            if (update(
                    c,
                    "UPDATE batch SET quantity=quantity-? WHERE id=? AND quantity>=?",
                    a.quantity(),
                    a.batchId(),
                    a.quantity())
                != 1) throw new IllegalArgumentException("Stock changed; retry the issue.");
            movement(c, a.batchId(), "ISSUE", -a.quantity(), ward.trim(), ref.trim(), today());
          }
          audit(c, "STOCK_ISSUE", quantity + " to " + ward);
          return plan;
        });
  }

  /** One readable line (batch, expiry, quantity and unit) per allocation. */
  public List<String> describe(List<Allocation> plan) throws SQLException {
    authorize(Permission.VIEW);
    var lines = new ArrayList<String>();
    try (var c = factory.open()) {
      for (var a : plan) {
        var r =
            query(
                    c,
                    "SELECT b.batch_number,b.expiry_date,m.unit FROM batch b JOIN medicine m ON"
                        + " m.id=b.medicine_id WHERE b.id=?",
                    a.batchId())
                .get(0);
        lines.add(
            r.get("batch_number")
                + " • expires "
                + r.get("expiry_date")
                + " • "
                + a.quantity()
                + " "
                + r.get("unit"));
      }
    }
    return lines;
  }

  public void count(int batch, int counted, String reason) throws SQLException {
    authorize(Permission.COUNT);
    nonnegative(counted);
    required(reason, "Count reason", 200);
    transaction(
        c -> {
          var rows = query(c, "SELECT quantity FROM batch WHERE id=?", batch);
          if (rows.isEmpty()) throw new IllegalArgumentException("Batch not found.");
          int expected = n(rows.get(0), "quantity"), variance = counted - expected;
          insert(
              c,
              "INSERT INTO stock_count(batch_id,expected,counted,variance,reason,user_id)"
                  + " VALUES(?,?,?,?,?,?)",
              batch,
              expected,
              counted,
              variance,
              reason.trim(),
              session.id());
          update(c, "UPDATE batch SET quantity=? WHERE id=?", counted, batch);
          if (variance != 0)
            movement(c, batch, "ADJUSTMENT", variance, null, reason.trim(), today());
          audit(c, "STOCK_COUNT", "Batch " + batch + " variance " + variance);
          return null;
        });
  }

  public void saveUser(Integer id, String username, Role role, boolean enabled, String password)
      throws SQLException {
    authorize(Permission.USERS);
    required(username, "Username", 60);
    if (role == null) throw new IllegalArgumentException("Select a role.");
    if (session.role() != Role.SYSTEM_ADMINISTRATOR && role == Role.SYSTEM_ADMINISTRATOR)
      throw new SecurityException("Only a system administrator can assign that role.");
    String hash = id == null ? Passwords.hash(password) : null;
    transaction(
        c -> {
          if (id != null) {
            var rows = query(c, "SELECT role FROM app_user WHERE id=?", id);
            if (rows.isEmpty()) throw new IllegalArgumentException("User not found.");
            if (rows.get(0).get("role").equals("SYSTEM_ADMINISTRATOR")
                && session.role() != Role.SYSTEM_ADMINISTRATOR)
              throw new SecurityException("Only a system administrator can edit this account.");
            if (id == session.id() && (!enabled || role != session.role()))
              throw new IllegalArgumentException(
                  "You cannot disable yourself or change your own role.");
            if (rows.get(0).get("role").equals("SYSTEM_ADMINISTRATOR")
                && (!enabled || role != Role.SYSTEM_ADMINISTRATOR)
                && query(
                        c,
                        "SELECT id FROM app_user WHERE role='SYSTEM_ADMINISTRATOR' AND active=1 AND"
                            + " id<>?",
                        id)
                    .isEmpty())
              throw new IllegalArgumentException("Keep an active system administrator.");
            update(
                c,
                "UPDATE app_user SET username=?,role=?,active=? WHERE id=?",
                username.trim(),
                role.name(),
                enabled,
                id);
          } else
            insert(
                c,
                "INSERT INTO app_user(username,password_hash,role,active,must_change)"
                    + " VALUES(?,?,?,?,1)",
                username.trim(),
                hash,
                role.name(),
                enabled);
          audit(c, "USER_SAVE", username);
          return null;
        });
  }

  public void resetPassword(int id, String temporary) throws SQLException {
    authorize(Permission.USERS);
    String hash = Passwords.hash(temporary);
    transaction(
        c -> {
          var rows = query(c, "SELECT role FROM app_user WHERE id=?", id);
          if (rows.isEmpty()) throw new IllegalArgumentException("User not found.");
          if (rows.get(0).get("role").equals("SYSTEM_ADMINISTRATOR")
              && session.role() != Role.SYSTEM_ADMINISTRATOR)
            throw new SecurityException("Only a system administrator can reset this account.");
          update(
              c,
              "UPDATE app_user SET password_hash=?,must_change=1,failed_attempts=0 WHERE id=?",
              hash,
              id);
          audit(c, "PASSWORD_RESET", "User " + id);
          return null;
        });
  }

  /** Saves a verified copy of the whole database to a new .db file and returns its path. */
  public Path backup(String path) throws SQLException {
    authorize(Permission.BACKUP);
    Path file = newBackupFile(path);
    // Audited before copying, so the backup itself records that it was taken.
    transaction(
        c -> {
          audit(c, "BACKUP", file.toString());
          return null;
        });
    try {
      Database.backupTo(factory, file);
    } catch (SQLException | RuntimeException e) {
      try {
        transaction(
            c -> {
              audit(c, "BACKUP_FAILED", file.toString());
              return null;
            });
      } catch (SQLException suppressed) {
        e.addSuppressed(suppressed);
      }
      throw e;
    }
    return file;
  }

  private static Path newBackupFile(String path) {
    required(path, "Backup file", 260);
    Path file;
    try {
      file = Path.of(path.trim());
    } catch (InvalidPathException e) {
      throw new IllegalArgumentException("Enter a valid backup file path.");
    }
    if (!file.isAbsolute()
        || !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".db"))
      throw new IllegalArgumentException("Enter a full backup file path ending in .db.");
    if (Files.exists(file))
      throw new IllegalArgumentException("That backup file already exists. Choose a new name.");
    try {
      Files.createDirectories(file.getParent());
    } catch (IOException e) {
      throw new IllegalArgumentException("Cannot create the backup folder " + file.getParent());
    }
    return file;
  }

  /**
   * Replaces all data with a verified backup in one transaction, after saving the current data to
   * safetyCopy. Every session, including this one, must sign in again afterwards.
   */
  public void restore(Path backupFile, Path safetyCopy) throws SQLException {
    authorize(Permission.BACKUP);
    Path source = backupFile.toAbsolutePath();
    Database.verifyBackup(source);
    newBackupFile(safetyCopy.toString());
    String operator = session.username();
    transaction(
        c -> {
          audit(c, "RESTORE_STARTED", source + "; current data saved to " + safetyCopy);
          return null;
        });
    Database.backupTo(factory, safetyCopy);
    try (var c = factory.open()) {
      try (var attach = c.prepareStatement("ATTACH DATABASE ? AS restore_source")) {
        attach.setString(1, source.toString());
        attach.execute();
      }
      try {
        c.setAutoCommit(false);
        try (var s = c.createStatement()) {
          s.execute("PRAGMA defer_foreign_keys=ON");
          for (int i = TABLES.size() - 1; i >= 0; i--)
            s.executeUpdate("DELETE FROM main." + TABLES.get(i));
          for (String table : TABLES)
            s.executeUpdate("INSERT INTO main." + table + " SELECT * FROM restore_source." + table);
          update(
              c,
              "INSERT INTO audit(user_id,action,detail) VALUES(NULL,'RESTORE',?)",
              "Restored from " + source + " by " + operator + "; previous data saved to "
                  + safetyCopy);
          c.commit();
        } catch (SQLException | RuntimeException e) {
          c.rollback();
          throw e;
        } finally {
          c.setAutoCommit(true);
        }
      } finally {
        try (var s = c.createStatement()) {
          s.execute("DETACH DATABASE restore_source");
        }
      }
    }
    session = null;
  }

  public List<Map<String, Object>> report(String type, LocalDate from, LocalDate to)
      throws SQLException {
    authorize(Permission.REPORT);
    if (from == null || to == null || to.isBefore(from))
      throw new IllegalArgumentException("Select a valid report date range.");
    if (type.equals("Variance")
        && session.role() != Role.ADMINISTRATOR
        && session.role() != Role.SYSTEM_ADMINISTRATOR)
      throw new SecurityException("Variance reports require an administrator.");
    var result =
        switch (type) {
          case "Stock" ->
              read(
                  "SELECT m.code,m.name,m.unit,COALESCE(SUM(CASE WHEN v.event_date<? THEN"
                      + " CAST(v.quantity AS bigint) ELSE 0 END),0) AS opening,COALESCE(SUM(CASE"
                      + " WHEN v.event_date BETWEEN ? AND ? AND v.type='RECEIPT' THEN"
                      + " CAST(v.quantity AS bigint) ELSE 0 END),0) AS received,COALESCE(SUM(CASE"
                      + " WHEN v.event_date BETWEEN ? AND ? AND v.type='ISSUE' THEN"
                      + " -CAST(v.quantity AS bigint) ELSE 0 END),0) AS issued,COALESCE(SUM(CASE"
                      + " WHEN v.event_date BETWEEN ? AND ? AND v.type='ADJUSTMENT' THEN"
                      + " CAST(v.quantity AS bigint) ELSE 0 END),0) AS"
                      + " adjustments,COALESCE(SUM(CASE WHEN v.event_date<=? THEN CAST(v.quantity"
                      + " AS bigint) ELSE 0 END),0) AS closing,m.reorder_level,MIN(CASE WHEN"
                      + " b.quantity>0 THEN b.expiry_date ELSE NULL END) AS next_expiry FROM"
                      + " medicine m LEFT JOIN batch b ON b.medicine_id=m.id LEFT JOIN movement v"
                      + " ON v.batch_id=b.id GROUP BY m.code,m.name,m.unit,m.reorder_level ORDER BY"
                      + " m.name",
                  from,
                  from,
                  to,
                  from,
                  to,
                  from,
                  to,
                  to);
          case "Consumption" ->
              read(
                  "SELECT m.name,v.ward,SUM(-CAST(v.quantity AS bigint)) AS issued FROM movement v"
                      + " JOIN batch b ON b.id=v.batch_id JOIN medicine m ON m.id=b.medicine_id"
                      + " WHERE v.type='ISSUE' AND v.event_date BETWEEN ? AND ? GROUP BY"
                      + " m.name,v.ward ORDER BY m.name,v.ward",
                  from,
                  to);
          case "Variance" ->
              read(
                  "SELECT"
                      + " m.name,b.batch_number,s.expected,s.counted,s.variance,s.reason,u.username,s.counted_at"
                      + " FROM stock_count s JOIN batch b ON b.id=s.batch_id JOIN medicine m ON"
                      + " m.id=b.medicine_id JOIN app_user u ON u.id=s.user_id WHERE"
                      + " date(s.counted_at) BETWEEN ? AND ? ORDER BY s.id",
                  from,
                  to);
          case "Supplier" ->
              read(
                  "SELECT s.name,(SELECT AVG(v.order_accuracy_percent) FROM supplier_review v WHERE"
                      + " v.supplier_id=s.id AND v.review_date BETWEEN ? AND ?) AS"
                      + " order_accuracy_percent, (SELECT AVG(v.price_variance_percent) FROM"
                      + " supplier_review v WHERE v.supplier_id=s.id AND v.review_date BETWEEN ?"
                      + " AND ?) AS price_variance_percent, COUNT(d.id) AS"
                      + " deliveries,COALESCE(SUM(CAST(d.quantity AS bigint)),0) AS"
                      + " received,COALESCE(SUM(CASE WHEN d.requisition_id IS NOT NULL THEN 1 ELSE"
                      + " 0 END),0) AS matched,COALESCE(SUM(CASE WHEN d.received_date<=r.due_date"
                      + " THEN 1 ELSE 0 END),0) AS on_time,COALESCE(SUM(CASE WHEN"
                      + " d.received_date>r.due_date THEN 1 ELSE 0 END),0) AS late FROM supplier s"
                      + " LEFT JOIN receipt d ON d.supplier_id=s.id AND d.received_date BETWEEN ?"
                      + " AND ? LEFT JOIN requisition r ON r.id=d.requisition_id GROUP BY"
                      + " s.id,s.name ORDER BY s.name",
                  from,
                  to,
                  from,
                  to,
                  from,
                  to);
          case "Expiry" ->
              read(
                  "SELECT m.name,b.batch_number,b.expiry_date,b.quantity FROM batch b JOIN medicine"
                      + " m ON m.id=b.medicine_id WHERE b.expiry_date BETWEEN ? AND ? ORDER BY"
                      + " b.expiry_date",
                  from,
                  to);
          default -> throw new IllegalArgumentException("Unknown report type.");
        };
    if (type.equals("Stock"))
      for (var row : result)
        row.put(
            "reorder_status",
            ((Number) row.get("closing")).longValue() <= n(row, "reorder_level")
                ? "REORDER"
                : "OK");
    if (type.equals("Supplier"))
      for (var row : result) {
        long matched = ((Number) row.get("matched")).longValue();
        row.put(
            "on_time_percent",
            matched == 0
                ? "N/A"
                : String.format(
                    java.util.Locale.ROOT,
                    "%.1f",
                    100.0 * ((Number) row.get("on_time")).longValue() / matched));
      }
    return result;
  }
}
