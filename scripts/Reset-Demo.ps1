param([string]$Config = (Join-Path (Split-Path $PSScriptRoot -Parent) 'config\database.properties'))
$ErrorActionPreference = 'Stop'
# Resets the FICTIONAL demonstration: the current database file is moved into the backup folder and
# the application recreates and reseeds it, with dates relative to today, at its next launch.
if (-not (Test-Path -LiteralPath $Config)) { throw "Configuration not found: $Config" }
$settings = @{}
foreach ($line in Get-Content -LiteralPath $Config) {
 if ($line -match '^\s*([^#!=\s][^=]*?)\s*=\s*(.*?)\s*$') { $settings[$Matches[1]] = $Matches[2] }
}
if ($settings['database.demo'] -ne 'true') { throw 'database.demo is not true. This reset only applies to the fictional demonstration database.' }
if (Get-Process -Name 'HospitalMedicine' -ErrorAction SilentlyContinue) { throw 'Close Hospital Medicine on this computer first.' }
$base = [IO.Path]::GetDirectoryName((Resolve-Path -LiteralPath $Config).Path)
$databaseSetting = '../data/HospitalMedicine.db'
if ($settings['database.file']) { $databaseSetting = $settings['database.file'] }
$backupSetting = '../backups'
if ($settings['backup.directory']) { $backupSetting = $settings['backup.directory'] }
$database = [IO.Path]::GetFullPath((Join-Path $base $databaseSetting))
$backups = [IO.Path]::GetFullPath((Join-Path $base $backupSetting))
if (-not (Test-Path -LiteralPath $database)) { Write-Output "No demonstration database at $database; the next launch creates a fresh one."; return }
New-Item -ItemType Directory -Force $backups | Out-Null
$saved = Join-Path $backups ('HospitalMedicine-before-demo-reset-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.db')
Move-Item -LiteralPath $database -Destination $saved
foreach ($suffix in '-wal', '-shm') { if (Test-Path -LiteralPath ($database + $suffix)) { Move-Item -LiteralPath ($database + $suffix) -Destination ($saved + $suffix) } }
Write-Output "Previous demonstration data saved to $saved"
Write-Output 'Start Hospital Medicine to create a fresh demonstration database.'
