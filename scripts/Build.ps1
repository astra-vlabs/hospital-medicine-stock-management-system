param([string]$JdkHome = $env:JAVA_HOME, [string]$Maven)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location -LiteralPath $root
if (-not $JdkHome -or -not (Test-Path (Join-Path $JdkHome 'bin/jpackage.exe'))) { throw 'Set JdkHome to a Java 17 JDK.' }
# Windows PowerShell turns native stderr into errors; java -version writes to stderr.
$ErrorActionPreference = 'Continue'
$version = & (Join-Path $JdkHome 'bin/java.exe') -version 2>&1 | Out-String
$ErrorActionPreference = 'Stop'
if ($version -notmatch 'version "17\.') { throw 'This distribution must be built using Java 17.' }
$env:JAVA_HOME = $JdkHome
if (-not $Maven) {
 $candidates = @(Join-Path $root 'tools/apache-maven-3.9.9/bin/mvn.cmd')
 $onPath = Get-Command mvn.cmd -ErrorAction SilentlyContinue
 if ($onPath) { $candidates += $onPath.Source }
 $candidates += Get-ChildItem (Join-Path $env:USERPROFILE '.m2/wrapper/dists') -Recurse -Filter mvn.cmd -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | ForEach-Object { $_.FullName }
 $Maven = $candidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
}
if (-not $Maven) { throw 'Maven was not found. Install Maven 3.9 or pass -Maven PATH_TO_mvn.cmd.' }
& $Maven --no-transfer-progress clean verify
if ($LASTEXITCODE -ne 0) { throw 'Build or tests failed.' }
$inputDir = Join-Path $root 'target/package-input'
New-Item -ItemType Directory -Force $inputDir | Out-Null
Copy-Item -LiteralPath 'target/medicine-stock-1.0.0.jar' -Destination $inputDir
Get-ChildItem 'target/lib' -Filter '*.jar' | Copy-Item -Destination $inputDir
$output = Join-Path $root ('dist/build-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
& (Join-Path $JdkHome 'bin/jpackage.exe') --type app-image --name HospitalMedicine --app-version 1.0.0 --vendor 'Hospital Pharmacy' --icon src/main/resources/hospital.ico --input $inputDir --main-jar medicine-stock-1.0.0.jar --main-class org.hospital.Launcher --dest $output --java-options '-Dhospital.config=$APPDIR/../config/database.properties' --add-modules java.desktop,java.sql,java.management,jdk.unsupported
if ($LASTEXITCODE -ne 0) { throw 'jpackage failed.' }
$image = Join-Path $output 'HospitalMedicine'
# The database (data/) and backups/ are created beside the application on first launch.
Copy-Item config,scripts,docs -Destination $image -Recurse
Copy-Item README.md -Destination $image
Copy-Item -LiteralPath 'scripts/Start-HospitalMedicine.cmd' -Destination $image
Compress-Archive -Path $image -DestinationPath ($output + '/HospitalMedicine-USB.zip')
Write-Output "Windows application: $image"
Write-Output "USB archive: $output/HospitalMedicine-USB.zip"
