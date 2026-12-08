# Windows installation and USB transfer

The application runs on Windows x64 with its bundled Java 17 runtime. All data is stored in one SQLite database file beside the application. There is no database server to install, configure, start or license.

## Run the packaged application

1. Copy the complete `HospitalMedicine` folder (from `HospitalMedicine-USB.zip`) to a writable location, for example the user's Documents folder. Copy the whole folder: `app`, `runtime`, `config`, `scripts` and `docs` are all needed. Do not run it from `Program Files` or another read-only location, because the database and backups are written beside the application.
2. Double-click `HospitalMedicine.exe` (or `Start-HospitalMedicine.cmd`).
3. The first launch creates `data\HospitalMedicine.db`. The shipped configuration loads the fictional demonstration dataset (see DEMO-DATA.md). Sign in as `sysadmin` with `DemoHospital2026!` and choose a new password. Repeat for the role accounts you use.
4. Check that the Overview shows 12 medicines, 12,192 available units and seven attention rows. Issue 50 Paracetamol units as the pharmacist and confirm that the earliest-expiring batch is used. Record a receipt against an approved requisition as the storekeeper. Check Movement history and export a stock report.

## Configuration

`config/database.properties` is read at start-up. Relative paths are resolved from the `config` folder. In Windows paths, use `/` or `\\` rather than a single `\` (Java properties treat a single backslash as an escape).

| Setting | Default | Meaning |
|---|---|---|
| `database.file` | `../data/HospitalMedicine.db` | The SQLite database file. It is created on first launch, together with its folder. |
| `database.demo` | `false` (`true` in the shipped demo) | Load the fictional dataset when the database file is first created. Ignored for an existing database. |
| `backup.directory` | `../backups` | Folder for automatic and suggested manual backups. |
| `backup.daily` | `true` | Save a verified automatic copy the first time the application opens each day. |
| `backup.keep` | `14` | Number of automatic copies kept; older automatic copies are deleted. Manual backups are never deleted. |

Source launches can point to another file with `-Dhospital.config=ABSOLUTE_PATH` or the `HOSPITAL_CONFIG` environment variable. `config/database.properties.example` is the template for a real installation.

## Real installation without demonstration data

Set `database.demo=false` before the first launch, or point `database.file` at a new file name. The first launch then shows **First-time setup**: create the System Administrator account, sign in with it and add staff accounts under Users & audit. Never load demonstration accounts into a database holding real hospital records.

## Workstations and concurrent use

SQLite is a single-computer database. Several application windows on the same PC can work at the same time: each save takes the database write lock, and a second save waits up to 15 seconds for it. A stock issue re-reads balances inside its transaction, so concurrent issues can never oversell a batch.

Do not place the database file on a network share for simultaneous use from several PCs. Network file-system locking is unreliable for SQLite and can corrupt the database. A deployment where several workstations share live stock needs a server database. The earlier SQL Server edition is archived (see below), or an application server could be added.

## Backup and recovery

- **Automatic:** the first time the application opens each day, it writes `backups\HospitalMedicine-auto-yyyyMMdd.db`, verifies it with SQLite's integrity check, and keeps the newest `backup.keep` copies. A failed automatic copy is logged and does not block work.
- **Manual:** System Administrator → Database backup → Create verified backup. The copy is a consistent snapshot taken while the application is in use.
- **Restore:** Database backup → Restore from backup. The chosen file is verified, and the current data is saved to `HospitalMedicine-before-restore-<time>.db`. All records are then replaced in one transaction, and every user signs in again.
- **Off-machine copies:** backups on the same disk do not survive disk failure or theft. Regularly copy the `backups` folder to separate storage, such as a USB drive kept elsewhere or a network share. Test a restore periodically.

Manual recovery without the application is possible but should be a last resort:

1. Close every Hospital Medicine window.
2. Move `HospitalMedicine.db` and any `HospitalMedicine.db-wal` / `HospitalMedicine.db-shm` files out of `data`.
3. Copy the backup into `data` as `HospitalMedicine.db`.

Never place a backup next to an old `-wal` file, because SQLite would apply that log to the wrong database.

## Transfer by USB

1. Close the application on the source PC so that all changes are written into `HospitalMedicine.db`.
2. Copy the complete `HospitalMedicine` folder, including `data` and `backups`, to the USB drive.
3. On the destination PC, copy the folder to a writable location and launch it. Alternatively, copy a fresh package plus one backup file, start the package with `database.demo=false`, and use Restore from backup. Restore requires the System Administrator created in setup; afterwards the accounts in the backup apply.

## Troubleshooting

- **"Unable to complete this action… database file":** check that the `data` folder exists and is writable, the disk is not full, and the USB drive (if used) is still connected. The application keeps the last data on screen and retries automatically every 15 seconds.
- **"Another user was saving at the same moment":** another window on this PC held the write lock for more than 15 seconds. Retry; nothing was saved.
- **Login failure:** after three unsuccessful attempts, an Administrator or System Administrator must reset the password. Resets clear the lockout and require a password change.
- **Duplicate record:** codes, usernames, medicine batch numbers, supplier names, issue references and supplier delivery-note/batch combinations must be unique. These comparisons ignore upper/lower case. Correct the input rather than re-entering the same receipt.
- **"The database file contains other tables":** `database.file` points at a SQLite file that was not created by Hospital Medicine. Choose a new file name.
- **Self-test:** `HospitalMedicine.exe --self-test C:\full\path\result.txt` writes PASS or FAIL, the Java version, the database file and the medicine count.

## Runtime recovery and logs

The dashboard refreshes data in place every 15 seconds. A temporary database failure keeps the window and last successful data visible, shows a non-fatal "Database temporarily unavailable" message and retries automatically. For troubleshooting, copy `%LOCALAPPDATA%\HospitalMedicine\logs\app.log` to your administrator. Logs contain timestamps, stack traces, refresh outcomes, database creation, automatic backups and deliberate-close/shutdown markers. The window fits the usable screen, remains resizable and scrolls longer forms.

## Build from source

You need a Java 17 JDK and Maven 3.9.

- `mvn clean verify` runs all tests. Each test uses its own temporary SQLite database, so no database setup is needed.
- `scripts/Run-Source.ps1` starts the application from the build output.
- `scripts/Build.ps1 -JdkHome 'PATH_TO_JDK_17'` runs the tests and builds the jpackage app image and the USB zip under `dist/build-*`. It finds Maven in `tools/`, on `PATH` or in the Maven wrapper cache, or you can pass `-Maven PATH_TO_mvn.cmd`.

The bundled runtime is copied from the JDK used for the build, so its licence governs redistribution (see THIRD-PARTY.md).

## Archived SQL Server edition

The previous Microsoft SQL Server edition is preserved in `archive/sqlserver-edition-source-2026-10-26.zip`. That snapshot includes its source, setup and backup scripts, documentation and verification record. Its SQL Server `.bak` files are in `archive/sqlserver-edition-backups`. Those backups can only be opened by SQL Server 2025 or newer; they cannot be restored into this SQLite edition directly. The demonstration data itself is regenerated identically by the SQLite seed.
