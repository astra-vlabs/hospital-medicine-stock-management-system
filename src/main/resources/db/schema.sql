-- Hospital Medicine Stock Management: SQLite schema, version 1 (PRAGMA user_version).
-- Database.initialize applies this to a new database file inside one transaction.
-- Dates are ISO-8601 text (yyyy-MM-dd) declared DATE; capture timestamps are local
-- 'yyyy-MM-dd HH:MM:SS' text declared DATETIME; flags are 0/1 declared BOOLEAN.
-- Codes, usernames, supplier names, batch numbers and references compare case-insensitively.
CREATE TABLE app_user(
  id INTEGER PRIMARY KEY,
  username TEXT NOT NULL COLLATE NOCASE UNIQUE,
  password_hash TEXT NOT NULL,
  role TEXT NOT NULL CHECK(role IN ('STOREKEEPER','PHARMACIST','ADMINISTRATOR','SYSTEM_ADMINISTRATOR')),
  active BOOLEAN NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
  failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK(failed_attempts>=0),
  must_change BOOLEAN NOT NULL DEFAULT 1 CHECK(must_change IN (0,1)));
CREATE TABLE medicine(
  id INTEGER PRIMARY KEY,
  code TEXT NOT NULL COLLATE NOCASE UNIQUE,
  name TEXT NOT NULL,
  unit TEXT NOT NULL,
  reorder_level INTEGER NOT NULL CHECK(reorder_level>=0),
  active BOOLEAN NOT NULL DEFAULT 1 CHECK(active IN (0,1)));
CREATE TABLE supplier(
  id INTEGER PRIMARY KEY,
  name TEXT NOT NULL COLLATE NOCASE UNIQUE,
  contact TEXT NOT NULL,
  phone TEXT NOT NULL,
  email TEXT NOT NULL,
  active BOOLEAN NOT NULL DEFAULT 1 CHECK(active IN (0,1)));
CREATE TABLE requisition(
  id INTEGER PRIMARY KEY,
  medicine_id INTEGER NOT NULL REFERENCES medicine(id),
  supplier_id INTEGER NOT NULL REFERENCES supplier(id),
  quantity INTEGER NOT NULL CHECK(quantity>0),
  delivered INTEGER NOT NULL DEFAULT 0 CHECK(delivered>=0),
  due_date DATE NOT NULL,
  status TEXT NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','APPROVED','ORDERED','PARTIAL','FULFILLED','CANCELLED')),
  created_by INTEGER NOT NULL REFERENCES app_user(id),
  approved_by INTEGER REFERENCES app_user(id),
  created_at DATETIME NOT NULL DEFAULT (datetime('now','localtime')),
  CHECK(delivered<=quantity));
CREATE TABLE batch(
  id INTEGER PRIMARY KEY,
  medicine_id INTEGER NOT NULL REFERENCES medicine(id),
  supplier_id INTEGER NOT NULL REFERENCES supplier(id),
  batch_number TEXT NOT NULL COLLATE NOCASE,
  expiry_date DATE NOT NULL,
  quantity INTEGER NOT NULL CHECK(quantity>=0),
  UNIQUE(medicine_id,batch_number));
CREATE TABLE receipt(
  id INTEGER PRIMARY KEY,
  batch_id INTEGER NOT NULL REFERENCES batch(id),
  supplier_id INTEGER NOT NULL REFERENCES supplier(id),
  requisition_id INTEGER REFERENCES requisition(id),
  quantity INTEGER NOT NULL CHECK(quantity>0),
  delivery_note TEXT NOT NULL COLLATE NOCASE,
  received_date DATE NOT NULL,
  user_id INTEGER NOT NULL REFERENCES app_user(id),
  created_at DATETIME NOT NULL DEFAULT (datetime('now','localtime')),
  UNIQUE(supplier_id,delivery_note,batch_id));
CREATE TABLE stock_issue(
  id INTEGER PRIMARY KEY,
  reference TEXT NOT NULL COLLATE NOCASE UNIQUE,
  medicine_id INTEGER NOT NULL REFERENCES medicine(id),
  quantity INTEGER NOT NULL CHECK(quantity>0),
  ward TEXT NOT NULL,
  user_id INTEGER NOT NULL REFERENCES app_user(id),
  created_at DATETIME NOT NULL DEFAULT (datetime('now','localtime')));
CREATE TABLE movement(
  id INTEGER PRIMARY KEY,
  batch_id INTEGER NOT NULL REFERENCES batch(id),
  type TEXT NOT NULL CHECK(type IN ('RECEIPT','ISSUE','ADJUSTMENT')),
  quantity INTEGER NOT NULL CHECK(quantity<>0),
  ward TEXT,
  reference TEXT NOT NULL,
  user_id INTEGER NOT NULL REFERENCES app_user(id),
  event_date DATE NOT NULL,
  created_at DATETIME NOT NULL DEFAULT (datetime('now','localtime')));
CREATE TABLE stock_count(
  id INTEGER PRIMARY KEY,
  batch_id INTEGER NOT NULL REFERENCES batch(id),
  expected INTEGER NOT NULL,
  counted INTEGER NOT NULL CHECK(counted>=0),
  variance INTEGER NOT NULL,
  reason TEXT NOT NULL,
  user_id INTEGER NOT NULL REFERENCES app_user(id),
  counted_at DATETIME NOT NULL DEFAULT (datetime('now','localtime')));
CREATE TABLE audit(
  id INTEGER PRIMARY KEY,
  user_id INTEGER REFERENCES app_user(id),
  action TEXT NOT NULL,
  detail TEXT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT (datetime('now','localtime')));
CREATE TABLE supplier_review(
  id INTEGER PRIMARY KEY,
  supplier_id INTEGER NOT NULL REFERENCES supplier(id),
  review_date DATE NOT NULL,
  order_accuracy_percent REAL NOT NULL CHECK(order_accuracy_percent BETWEEN 0 AND 100),
  price_variance_percent REAL NOT NULL,
  notes TEXT NOT NULL);
CREATE INDEX ix_batch_fefo ON batch(medicine_id,expiry_date,id);
CREATE INDEX ix_movement_date ON movement(event_date,batch_id);
CREATE INDEX ix_movement_batch ON movement(batch_id);
CREATE INDEX ix_receipt_req ON receipt(requisition_id);
CREATE INDEX ix_receipt_supplier ON receipt(supplier_id,received_date);
