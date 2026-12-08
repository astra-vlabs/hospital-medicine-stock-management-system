# Hospital Medicine Stock Management System

A Java 17 and JavaFX desktop application that stores its data in an embedded SQLite database file. There is no database server to install. It is based on Chapters 3, 4 and Appendix A of the project dissertation (`docs/dissertation-chapters-1-5.docm`). Chapter 5's deferred delivery matching and supplier performance are also implemented.

The fictional demo contains 12 medicines, 22 batches, five suppliers, 46 receipt/issue transactions, 12 requisitions, three stock counts and ten supplier reviews. See [the demo walkthrough](docs/DEMO-DATA.md) for expected balances, alerts and FEFO examples.

Start with [the installation guide](docs/INSTALLATION.md), [user guide](docs/USER-GUIDE.md), [requirements and decisions](docs/REQUIREMENTS.md) and [verification record](docs/VERIFICATION.md).

## Run

**Packaged:** copy the complete `HospitalMedicine` folder to a writable location and double-click `HospitalMedicine.exe` or `Start-HospitalMedicine.cmd`. The package contains its Java runtime. The first launch creates `data\HospitalMedicine.db` and, with the shipped demo configuration, loads the fictional dataset.

**From source:** build with `mvn clean verify` (Java 17 JDK, Maven 3.9), then run `scripts/Run-Source.ps1`.

**Windows USB package:** run `scripts/Build.ps1 -JdkHome 'PATH_TO_JAVA_17_JDK'`. The output is in a timestamped `dist/build-*` directory. Copy the complete `HospitalMedicine` directory, not only the EXE.

Settings are in `config/database.properties`: the database file, demo data on/off, the backup folder and automatic backup retention. For a real installation, set `database.demo=false` before the first launch. The application then asks for the first System Administrator account.

## Demo credentials

All four accounts initially use **DemoHospital2026!** and require a password change at first login:

| Username | Role |
|---|---|
| storekeeper | Storekeeper |
| pharmacist | Pharmacist |
| administrator | Administrator |
| sysadmin | System Administrator |

These credentials exist only in the demo seed. Never load demo accounts into a real hospital database. `scripts/Reset-Demo.ps1` returns the demo to its opening state, with dates rebased to today.

## Implemented workflows

- **Accounts:** authentication uses salted PBKDF2-SHA256 hashes, a three-attempt account lockout, forced temporary-password change and account administration. A first-run setup screen creates the System Administrator on an empty database.
- **Catalogue:** medicine and supplier catalogues can be edited and deactivated while preserving history.
- **Receipts and requisitions:**
  - Stock receipts validate dates, batch identity, delivery notes and approved requisitions.
  - Requisition deliveries can be partial and close automatically when fully delivered; over-delivery is rejected.
- **Issuing:** issues split across batches in expiry-date order, with ID as the tie breaker, and reject expired stock. The confirmation lists each batch, its expiry and the quantity taken.
- **Transactions:** receipt, issue, count, requisition, backup/restore and audit changes run as transactions holding SQLite's write lock, so concurrent issues on one PC wait for each other and never oversell.
- **Balances:** stock balances are derived from batch quantities; reports reconstruct balances from signed movements. The live view refreshes every 15 seconds and immediately after writes.
- **Alerts:** the dashboard flags stock at or below its reorder level and batches within 30 days of expiry. Expired stock remains on hand but is unavailable to issue.
- **Stock counts:** physical counts record signed variances and adjustment movements.
- **Reports:** date-filtered stock, consumption, variance, expiry and supplier reports export as paginated PDFs. Purchase requisitions also export as PDFs for sending to suppliers.
- **Backups:**
  - System Administrators create verified backup files and restore them in the application. A safety copy of the current data is saved first.
  - An automatic verified copy is saved once a day, keeping the newest 14.

## Architecture and operational boundaries

- `HospitalApp` is the JavaFX presentation layer.
- `StockService` enforces application authorization and business transactions.
- `Domain` contains pure stock and validation rules.
- `Database` handles configuration, the SQLite connection, schema creation, backup and parameterized JDBC access.
- `Passwords` handles password hashes, and `PdfReports` renders reports.
- The schema and demo seed are application resources under `src/main/resources/db`.

SQLite keeps the whole database in one local file. Several windows on the same PC can work concurrently, but the file must not be shared over a network for simultaneous use from several PCs. Shared multi-workstation stock needs a server database; the earlier SQL Server edition is archived under `archive/`. Anyone with file access to the database can bypass application roles, so protect the folder with Windows file permissions. The code does not claim hospital production certification, clinical dispensing approval or patient-record functionality. The application does not email suppliers automatically; exported orders are ready for authorized staff to send.

Persistent runtime logs are under `%LOCALAPPDATA%\HospitalMedicine\logs`. See `docs/VERIFICATION.md` for test and run evidence.
