# Verification record

## SQLite edition - 26 October 2026

At the project owner's request, the Microsoft SQL Server back end was replaced by an embedded SQLite database file, so the system runs without a database server or Docker. The SQL Server edition is archived in `archive/sqlserver-edition-source-2026-10-26.zip`, and its `.bak` files are in `archive/sqlserver-edition-backups/`. Verification ran on this development PC: Windows 11, Oracle JDK 17.0.18, Maven 3.9.16, sqlite-jdbc 3.53.4.0 (SQLite 3.53.4).

- **Automated tests: 43 run, 0 failures, 0 errors, 0 skipped** (`mvn clean verify`, repeated inside `scripts/Build.ps1`). Every test uses its own temporary SQLite database, so nothing is skipped for lack of a server.
  - DomainTest: 10 tests.
  - ServiceTest: 24 tests, including concurrent issues that never oversell and verified backup and restore.
  - DatabaseTest: 5 tests. Schema creation, refusal to modify an unrelated database file, one-time first administrator setup, config path resolution, and daily automatic backup with retention.
  - DemoDatasetTest: 3 tests.
  - UiSmokeTest: 1 test, covering all 13 screens and the first-run setup screen.
- **Demo dataset.** The regenerated SQLite seed produces a manifest identical to the SQL Server edition's: 12 medicines, 22 batches, 50 movements, 12,192 available and 12,204 physical units, three low-stock alerts, three expiring alerts and one expired hold. DemoDatasetTest confirmed the movement and delivery invariants and the FEFO issue of 500 Paracetamol as 445 from PARA500-2026-01 plus 55 from PARA500-2026-02. It also confirmed that all four demo accounts require a first-login password change.
- **Backup and restore.** A backup is written with `VACUUM INTO` and then passes `PRAGMA integrity_check`. Restore rejects non-database files and users without the backup permission. A restore replaced issued stock with the backed-up balance, kept the post-backup state in the safety copy, and signed the operator out.
- **Packaged application.** `scripts/Build.ps1` produced `dist/build-*/HospitalMedicine` and `HospitalMedicine-USB.zip`, about 48 MB. On its first launch, `HospitalMedicine.exe --self-test` wrote:
  - PASS, with bundled Java 17.0.18, JavaFX/PDF loaded and Database SQLite 3.53.4.
  - It created `data\HospitalMedicine.db` with 12 medicines, and saved and verified `backups\HospitalMedicine-auto-<date>.db`.
  - No WAL side files remained after exit.
- **Demo reset.** `scripts/Reset-Demo.ps1` refused to run with `database.demo=false`. With the demo setting, it moved the database to `backups\HospitalMedicine-before-demo-reset-<time>.db`, and the next launch recreated the demo.
- **Screenshots and reports.** Screenshots and example PDFs in `docs/examples` were regenerated from this build.

**Limits.** SQLite supports concurrent use on one PC only; a multi-PC deployment sharing the file over a network was neither supported nor tested. Clinical user acceptance and long-running soak tests of the SQLite edition have not been repeated. The bundled runtime of this test package comes from Oracle JDK 17.0.18. Build distribution packages with an OpenJDK 17 distribution (see THIRD-PARTY.md).

## SQL Server edition (archived) - 7 and 8 October 2026

Everything below records the earlier SQL Server edition. Its scripts and SQL Server-specific steps are in the archive and no longer apply to the current code.

Demo/backup verified on 7 October 2026 after Windows reboot; refresh and responsive-window release verified on 8 October 2026, using Java 17.0.16, JavaFX and Microsoft SQL Server Express 17.00.1000 (SQL Server 2025), local instance HOSPITAL on TCP 14333.

## Refresh and responsive-window release - 8 October 2026

The user reported unexpected shutdowns on two PCs. A separate original packaged EXE stayed open for a 21-minute observation here, so the reported shutdown was not reproduced and a native-crash root cause is not claimed. Inspection confirmed that each 15-second refresh recreated the entire screen/table, background failures opened blocking alerts, changing a password could leave an earlier refresh timer running, and fixed 1280x820 scenes/minimum 1050x720 windows exceeded smaller usable desktops.

Implemented: in-place refresh of Overview, Medicines, Batches and Movement history; unchanged table data is retained rather than replaced; search/selection are preserved; one timer and one worker prevent overlapping refresh jobs; background database failures retain the existing data and show a non-modal retry message. JavaFX Task handlers update the UI on the FX thread. Login/password values are captured before background execution. Connections/statements/results use try-with-resources; the external SQL connection has bounded login/socket timeouts. Main-window implicit exit is disabled; a deliberate Windows close logs USER_CLOSE and exits. Global uncaught exceptions, connectivity stack traces, successful dashboard refreshes and JVM shutdown are logged to `%LOCALAPPDATA%/HospitalMedicine/logs/app.log` (a suffix can be used if another process already owns the log).

The decorated, resizable Stage uses Screen.getPrimary().getVisualBounds() and a margin instead of a fixed oversized scene. Login and content scroll vertically, toolbars/metrics wrap, form columns expand/shrink, and password dialogs scroll. Fonts were not reduced.

- **Final full live SQL suite: 37 tests passed, zero failures/errors/skips**, at 11:15:13 on 8 October. UI assertions include 12 repeated in-place refreshes with exactly one set of controls, injected connection loss without a modal/closed window, subsequent recovery, actual Stage/Scene bounds, decorated/resizable windows and reachable password-dialog buttons.
- **Actual packaged EXE continuously logged in on Overview for more than 32 minutes**, starting 10:45:26 and monitored through 11:17:47. Every process sample remained present/responding; worker/native handles stayed stable. More than 120 successful automatic refreshes were logged. It was still visibly logged in at 11:20 with 12 medicines, 12,192 units and seven alert rows. The tested JAR SHA-256 is `971277BF46BC633D190B698C8629DAE781FB9B18B0366A769F34F821A46C0DE3`.
- Real SQL service outage: SQL Server and SQL Browser stopped at 10:47:51. The same EXE remained open, retained data and visibly displayed “Database connection temporarily unavailable - retrying automatically”. SQL restarted at 10:49:08 while Browser remained stopped; REFRESH_OK resumed by 10:49:38. Browser's original running state was restored at 10:50:08. Recovery needed no application restart.
- The final EXE diagnostic connected to the real HospitalMedicine database after recovery: bundled Java 17.0.16, JavaFX/PDF loaded, Microsoft SQL Server 17.00.1000, 12 medicines. Local/demo endpoints remain localhost:14333 with encrypt=true;trustServerCertificate=true and integrated authentication. No test database or forced UI-scale override is shipped in configuration.

| Resolution | Scaling | Verification |
| --- | --- | --- |
| 1920x1080 | 100% | Actual Windows setting; all major screens/dialog and Stage/Scene checks passed |
| 1920x1080 | 125% | Actual Windows setting; full 37-test live suite and all screens/dialog passed |
| 1920x1080 | 150% | Actual Windows setting; all major screens/dialog and Stage/Scene checks passed |
| 1366x768 | 100% | Actual Windows setting; all major screens/dialog and Stage/Scene checks passed |
| 1366x768 | 125% | Actual Windows setting; all major screens/dialog and Stage/Scene checks passed |
| 1366x768 | 150% | **Simulated with JavaFX glass.win.uiScale=150%**; Windows offers only 100/125% here. All screens/dialog passed at effective visual bounds 911x472. Separate native EXE verified title-bar controls, password dialog and scrolling to all stock-receipt buttons. Actual Windows 150% at this resolution remains unverified. |

Original Windows 1920x1080 / 125% settings were restored. Source snapshots temporarily pin the root's preferred size to the real viewport during capture, avoiding JavaFX snapshot remeasurement changing the test Scene. Current screenshots include login, 12 main screens, change-password dialog and the native laptop receipt-bottom example. The native laptop screenshot uses the explicitly labelled simulated 150% setting.

Evidence in USB-Transfer/Source/Verification includes refresh-build.log, refresh-live-tests.log, the native process samples/session/result, runtime exception/refresh/shutdown log, real service-outage timestamps, native diagnostic, six display logs and current JUnit XML. Previous backup/dataset evidence is retained as dated evidence. The genuine demo backup and SQL seed were unchanged by this UI fix; the previous successful clean restore remains recorded below. Only the final verified application is shipped in the USB application folder, and all previously supplied ZIP paths are regenerated.

## Refreshed demo baseline

The genuine main database and delivery backup contain 12 medicines, five fictional suppliers, 22 batches, 22 receipts, 24 issue headers, 50 signed movements, 12 requisitions, three stock counts, ten dated supplier reviews, four demo accounts and 100 seed audit entries. See DEMO-DATA.md and database/demo-manifest.json for individual balances and examples. Operational activity adds audit entries and changes balances normally.

Available units total 12,192; physical units total 12,204. Three medicines trigger low stock, three positive batches expire within 30 days, and one batch is expired/on hold. Five requisitions are open: Pending, Approved, Ordered and two Partially Delivered; seven are Completed (stored as FULFILLED). All dates are relative when the seed runs; a backup preserves its original dates.

## Completed checks

- **37 automated tests passed against live Microsoft SQL Server: zero failures, errors or skips.** The final Java 17 build runs all domain/service tests, native SQL backup tests, three full-dataset tests and the JavaFX screen smoke test.
- Dataset checks verified exact table counts, nonnegative batches, sum of signed movements equal to every batch balance, issue headers equal to their batch issue movements, and linked receipts equal to requisition delivered totals.
- Tests verified 12,192 available/12,204 physical units, three low-stock/three expiry/one expired-hold alerts, five open requisitions, useful current-month consumption and supplier reviews with varying scores/timeliness.
- Actual seeded FEFO issuing was exercised in the disposable HospitalMedicine_Test_Demo database: 500 Paracetamol tablets allocated 445 from PARA500-2026-01 and 55 from PARA500-2026-02. Total became 1,445; the test restored the opening quantities afterward.
- Stock report closing balances matched physical stock. Consumption, variance, supplier and expiry reports contained meaningful data. Eight example PDFs (including movement, low stock and audit) were exported from the full dataset. Refreshed JavaFX screenshots cover all 13 screens; overview and requisition screens were visually checked.
- Ordered requisitions accept matching deliveries, reject repeated ordering, fulfil correctly, and appear in the receipt selector. Supplier report averages dated order-accuracy and price-variance review scores; this is synthetic review data, not an invoice/pricing ledger.
- The final jpackage executable loaded its bundled Java 17, JavaFX/PDF libraries and Microsoft JDBC/native Windows authentication, connected to HospitalMedicine and read 12 medicine records.
- The actual rebuilt EXE authenticated sysadmin in a disposable full-demo copy and visibly displayed 12 medicines, 12,192 available units and seven attention rows. Main demo passwords were preserved; first-login password change remains required for fresh demo accounts. Earlier post-reboot main-database storekeeper authentication displayed the expected password-change prompt without a certificate error.
- The rebuilt package's own JAR/dependencies were used to authenticate and commit AMLO5 reorder=201 in the disposable copy. After closing the GUI and starting a fresh native EXE process, another fresh JVM using those same packaged classes read the committed value. It was reset to 200 afterward. The EXE diagnostic also passed after restart. This read/write check used the packaged application backend; the interactive GUI check verified login and display rather than claiming a completed GUI edit.
- SQL Server recreated HospitalMedicine-demo.bak using COPY_ONLY, INIT and CHECKSUM. RESTORE VERIFYONLY passed. It restored into a fresh HospitalMedicine_Test_Restore_DemoFinal20261007 database; all 11 application tables matched the source exactly, including supplier reviews, passwords, quantities and audit rows.
- Prior SQL-service restart comparisons passed. Current post-reboot connections and the final live suite passed. No operating-system restart was initiated by this verification.
- All local/demo runtime files, templates and setup/test helpers use localhost with encrypt=true and trustServerCertificate=true. Source Database.configured reads external settings; jpackage points to its adjacent config/database.properties. There is no development-PC hostname embedded in delivered connection settings.
- Previous app/source ZIP paths were replaced with the current delivery. The complete USB ZIP includes the Windows runtime/application, current real backup, source archive, reports/screenshots, verification evidence and signed SQL Express offline installer. Hashes identify the final executable, seed, source, backup and installer.

Evidence: USB-Transfer/Source/Verification contains the final build/test log, JUnit XML, refreshed table counts, restore comparison, native diagnostic, packaged UI and persistence logs. docs/examples contains the current screenshots and PDF reports.

## Repeating verification and limits

The ordinary service fixture recreates only HospitalMedicine_Test_Verification. Refresh-Demo.ps1 -DatabaseName HospitalMedicine_Test_Demo creates the separate full-demo test copy; that specially named disposable copy disables mandatory first-change for its synthetic accounts. Run Run-SqlTests.ps1 with Java 17 and the matching authentication DLL. These tests must never target a production server. Source-only runs without SQL skip the full-demo and native backup checks.

To repeat the native check, run HospitalMedicine.exe --self-test ABSOLUTE_RESULT_FILE. Refresh-Demo.ps1 -ReplaceDemoData -Backup is an explicit reset of an existing marked four-account academic demo, preserves passwords/account status and saves a recovery backup before replacing operational records.

LAN connectivity, a second physical PC/USB transfer, clinical user acceptance, production permissions/performance and daily Task Scheduler installation remain untested. Restore requires SQL Server 2025 (17.x) or newer; compatible Microsoft-signed Express media is included. LAN deployments should use a trusted certificate and trustServerCertificate=false rather than the local-demo setting. A restored backup's expiry alerts change as time passes; regenerate/reseed a fresh demo when rebasing dates is required.
