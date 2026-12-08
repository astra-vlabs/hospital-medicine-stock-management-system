# Specification traceability and implementation decisions

The principal source is `docs/dissertation-chapters-1-5.docm`, Chapters 3 and 4 and Appendix A. The extracted text is retained in `docs/dissertation.txt`. Chapter 5 is guidance and does not remove requirements.

| Requested function | Implementation | Verification |
|---|---|---|
| Authentication and password hashing | Passwords, StockService.login, first-run administrator setup | Domain, service and setup tests |
| Four-role authorization | Domain role matrix, service authorization, UI navigation | Permission and session-revocation tests |
| Medicines and suppliers | Validated catalogue forms; edit/deactivate | Service validation and workflow tests |
| Batches and receipt | Batch identity, expiry/quantity validation, delivery-note recording | Receipt/rollback tests |
| Issuing and FEFO | Eligibility, ordered split allocation, serializable deduction | FEFO and stock issue tests |
| Balances and low-stock alerts | Derived totals, available stock threshold, automatic refresh | Balance and threshold tests |
| 30-day expiry alerts | Inclusive 30-day window and expired holds | Boundary and service alert tests |
| Requisitions and delivery matching | Pending/approved/ordered/partial/fulfilled/cancelled states | Match, over-delivery and pending tests |
| Supplier performance | Matched/on-time/late receipt metrics, dated accuracy/price reviews and PDF | Supplier report tests |
| Movement/audit trail | Signed movement rows and authenticated audit rows | Issue/count/auth workflow tests |
| Stock/consumption/variance reports | Movement reconstruction and date-filtered aggregation | Stock and variance assertions |
| User administration and password reset | Role controls, disable, lockout reset, forced change | Authentication and privilege tests |
| Validation and error handling | Service-level rules and friendly UI mapping | Invalid input/injection tests |
| Database backup and restore | SQLite VACUUM INTO snapshot with integrity check, daily automatic copy with retention, transactional in-app restore after a safety copy | Backup, restore, retention and invalid-file tests |
| Windows/USB distribution | Java 17 runtime bundled by jpackage | Build and executable smoke verification |

The data dictionary is extended with a delivery receipt entity, requisition state/delivered quantity, physical stock counts and immutable application-facing movement/audit history. Medicine quantities remain whole units, matching the dictionary. There is no negative batch stock.

Chapter 4's pseudocode omits batch allocation; the implementation uses full FEFO instead. The manual's wording highlights items at or below reorder level, so that inclusive comparison wins over the pseudocode's strict less-than comparison. Expiry on today's date is held conservatively and cannot be issued. The 30-day alert is inclusive.

Appendix A grants Administrators user management, while Chapter 4 identifies a distinct System Administrator. Both are supported: Administrators manage operational roles; System Administrators control their own role and backups. System Administrators have all application permissions. Password reset clears the three-failure lockout and forces a change.

Chapter 4 contains references to both direct client/server database access and an application-server tier. The desktop technology is implemented as a JavaFX client using JDBC; there is no additional network API service.

**Database change (26 October 2026).** The technology specification names Microsoft SQL Server, and the first delivery used it. At the project owner's request the system now uses an embedded SQLite database so it runs without a database server. Consequences:

- Data lives in one file per installation. Concurrent use is supported on one PC. Several PCs must not share the file over a network, so a shared multi-workstation deployment needs a server database again; the SQL Server edition is archived.
- Serializable SQL Server transactions are replaced by SQLite transactions that take the write lock at BEGIN (IMMEDIATE) with a 15-second busy timeout. Writers are therefore fully serialized, and an issue re-reads balances under the lock.
- SQL Server's case-insensitive collation is kept for usernames, codes, supplier names, batch numbers, delivery notes and issue references (`COLLATE NOCASE`). Foreign keys are enforced on every connection.
- Native `.bak` backups and Task Scheduler jobs are replaced by verified SQLite backup files, an automatic daily copy and an in-application restore.
- The schema is created by the application on first launch. An empty non-demo database prompts for the first System Administrator instead of relying on a seed script. A browser interface is not created despite Appendix A's incidental browser wording.

Supplier communication is implemented as an electronic PDF purchase requisition. Actual email transmission needs a configured mail service and recipient authorization and is not performed automatically. Barcode scanners working as keyboard input can search medicine codes; camera-based QR decoding and dedicated hardware integration are outside the concrete requested modules.

Alerts are derived from current data and refreshed while visible. They are not duplicate persisted notifications. Historical reports use business dates; audit records retain capture timestamps. Stock report balances include expired physical stock and adjustments. Concurrent operations use serializable database transactions, so a deadlock or changed-stock conflict fails safely and the operator can retry.
